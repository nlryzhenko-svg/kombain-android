package io.nekohasekai.sagernet.bg.proto

import android.os.SystemClock
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.bg.AbstractInstance
import io.nekohasekai.sagernet.bg.GuardedProcessPool
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.fmt.ConfigBuildResult
import io.nekohasekai.sagernet.fmt.LOCALHOST
import io.nekohasekai.sagernet.fmt.buildConfig
import io.nekohasekai.sagernet.fmt.hysteria.HysteriaBean
import io.nekohasekai.sagernet.fmt.hysteria.buildHysteria1Config
import io.nekohasekai.sagernet.fmt.mieru.MieruBean
import io.nekohasekai.sagernet.fmt.mieru.buildMieruConfig
import io.nekohasekai.sagernet.fmt.naive.NaiveBean
import io.nekohasekai.sagernet.fmt.naive.buildNaiveConfig
import io.nekohasekai.sagernet.fmt.trojan_go.TrojanGoBean
import io.nekohasekai.sagernet.fmt.trojan_go.buildTrojanGoConfig
import io.nekohasekai.sagernet.ktx.*
import io.nekohasekai.sagernet.plugin.PluginManager
import kotlinx.coroutines.*
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import libcore.BoxInstance
import libcore.Libcore
import moe.matsuri.nb4a.net.LocalResolverImpl
import java.io.File
import io.nekohasekai.sagernet.fmt.mihomo.Mihomo
import io.nekohasekai.sagernet.fmt.mihomo.buildMihomoYaml
import io.nekohasekai.sagernet.fmt.mihomo.engineDecision
import io.nekohasekai.sagernet.fmt.v2ray.StandardV2RayBean
import io.nekohasekai.sagernet.fmt.v2ray.Xray
import io.nekohasekai.sagernet.fmt.v2ray.buildXrayConfig
import io.nekohasekai.sagernet.kombain.ActiveEngine
import java.net.InetSocketAddress
import java.net.Socket
import io.nekohasekai.sagernet.fmt.sudoku.Sudoku
import io.nekohasekai.sagernet.fmt.sudoku.SudokuBean
import io.nekohasekai.sagernet.fmt.sudoku.buildSudokuConfig

abstract class BoxInstance(
    val profile: ProxyEntity
) : AbstractInstance {

    lateinit var config: ConfigBuildResult
    lateinit var box: BoxInstance

    val pluginPath = hashMapOf<String, PluginManager.InitResult>()
    val pluginConfigs = hashMapOf<Int, Pair<Int, String>>()
    val externalInstances = hashMapOf<Int, AbstractInstance>()
    open lateinit var processes: GuardedProcessPool
    private var cacheFiles = ArrayList<File>()
    /** Local mihomo ports started by the last [launch]. The service waits for them off the main thread. */
    protected val mihomoPorts = ArrayList<Int>()
    fun isInitialized(): Boolean {
        return ::config.isInitialized && ::box.isInitialized
    }

    protected fun initPlugin(name: String): PluginManager.InitResult {
        return pluginPath.getOrPut(name) { PluginManager.init(name)!! }
    }

    protected open fun buildConfig() {
        config = buildConfig(profile)
    }

    protected open suspend fun loadConfig() {
        box = Libcore.newSingBoxInstance(config.config, LocalResolverImpl)
    }

    open suspend fun init() {
        buildConfig()
        for ((chain) in config.externalIndex) {
            chain.entries.forEachIndexed { index, (port, profile) ->
                val bean = profile.requireBean()
                val decision = profile.engineDecision()
                when {
                    decision.engine == ActiveEngine.MIHOMO -> {
                        if (!Mihomo.isAvailable()) error("Движок mihomo не входит в эту сборку для вашего процессора")
                        pluginConfigs[port] = profile.type to bean.buildMihomoYaml(port)
                    }

                    bean is TrojanGoBean -> {
                        initPlugin("trojan-go-plugin")
                        pluginConfigs[port] = profile.type to bean.buildTrojanGoConfig(port)
                    }

                    bean is MieruBean -> {
                        initPlugin("mieru-plugin")
                        pluginConfigs[port] = profile.type to bean.buildMieruConfig(port)
                    }

                    bean is NaiveBean -> {
                        initPlugin("naive-plugin")
                        pluginConfigs[port] = profile.type to bean.buildNaiveConfig(port)
                    }

                    bean is SudokuBean -> {
                        if (!Sudoku.isAvailable()) error("Sudoku не входит в эту сборку для вашего процессора")
                        pluginConfigs[port] = profile.type to bean.buildSudokuConfig(port)
                    }

                    bean is StandardV2RayBean && decision.engine == ActiveEngine.XRAY -> {
                        if (!Xray.isAvailable()) error("Движок Xray не входит в эту сборку для вашего процессора")
                        pluginConfigs[port] = profile.type to bean.buildXrayConfig(port)
                    }

                    bean is HysteriaBean -> {
                        initPlugin("hysteria-plugin")
                        pluginConfigs[port] = profile.type to bean.buildHysteria1Config(port) {
                            File(
                                app.cacheDir, "hysteria_" + SystemClock.elapsedRealtime() + ".ca"
                            ).apply {
                                parentFile?.mkdirs()
                                cacheFiles.add(this)
                            }
                        }
                    }
                }
            }
        }
        loadConfig()
    }

    /**
     * Same as [launch], but the port wait and `box.start()` run after the caller can
     * leave the main thread. Service startup uses this so a slow mihomo does not ANR.
     */
    open suspend fun launchReady() {
        startExternal()
        if (mihomoPorts.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                for (port in mihomoPorts) waitUntilOpen(port)
            }
        }
        box.start()
    }

    override fun launch() {
        startExternal()
        if (mihomoPorts.isNotEmpty()) {
            // URL tests call launch() on a background dispatcher and still need the port up.
            for (port in mihomoPorts) waitUntilOpenBlocking(port)
        }
        box.start()
    }

    private fun startExternal() {
        // TODO move, this is not box
        mihomoPorts.clear()
        val cacheDir = File(SagerNet.application.cacheDir, "tmpcfg")
        cacheDir.mkdirs()

        for ((chain) in config.externalIndex) {
            chain.entries.forEachIndexed { index, (port, profile) ->
                val bean = profile.requireBean()
                val decision = profile.engineDecision()
                val needChain = index != chain.size - 1
                val (profileType, config) = pluginConfigs[port] ?: (0 to "")

                when {
                    decision.engine == ActiveEngine.MIHOMO && config.isNotBlank() -> {
                        val dir = File(cacheDir, "mihomo_$port")
                        dir.mkdirs()
                        val configFile = File(dir, "config.yaml")
                        configFile.writeText(config)
                        cacheFiles.add(configFile)
                        val commands = mutableListOf(
                            Mihomo.executable().absolutePath, "-d", dir.absolutePath, "-f", configFile.absolutePath
                        )
                        processes.start(commands)
                        mihomoPorts.add(port)
                    }

                    externalInstances.containsKey(port) -> {
                        externalInstances[port]!!.launch()
                    }

                    bean is TrojanGoBean -> {
                        val configFile = File(
                            cacheDir, "trojan_go_" + SystemClock.elapsedRealtime() + ".json"
                        )
                        configFile.parentFile?.mkdirs()
                        configFile.writeText(config)
                        cacheFiles.add(configFile)

                        val commands = mutableListOf(
                            initPlugin("trojan-go-plugin").path, "-config", configFile.absolutePath
                        )

                        processes.start(commands)
                    }

                    bean is MieruBean -> {
                        val configFile = File(
                            cacheDir, "mieru_" + SystemClock.elapsedRealtime() + ".json"
                        )

                        configFile.parentFile?.mkdirs()
                        configFile.writeText(config)
                        cacheFiles.add(configFile)

                        val envMap = mutableMapOf<String, String>()
                        envMap["MIERU_CONFIG_JSON_FILE"] = configFile.absolutePath
                        envMap["MIERU_PROTECT_PATH"] = "protect_path"

                        val commands = mutableListOf(
                            initPlugin("mieru-plugin").path, "run",
                        )

                        processes.start(commands, envMap)
                    }

                    bean is SudokuBean -> {
                        val configFile = File(
                            cacheDir, "sudoku_" + SystemClock.elapsedRealtime() + ".json"
                        )
                        configFile.parentFile?.mkdirs()
                        configFile.writeText(config)
                        cacheFiles.add(configFile)
                        processes.start(mutableListOf(Sudoku.executable().absolutePath, "-c", configFile.absolutePath))
                    }

                    bean is StandardV2RayBean && decision.engine == ActiveEngine.XRAY -> {
                        val configFile = File(
                            cacheDir, "xray_" + SystemClock.elapsedRealtime() + ".json"
                        )
                        configFile.parentFile?.mkdirs()
                        configFile.writeText(config)
                        cacheFiles.add(configFile)

                        val commands = mutableListOf(
                            Xray.executable().absolutePath, "run", "-c", configFile.absolutePath
                        )
                        processes.start(commands)
                    }

                    bean is NaiveBean -> {
                        val configFile = File(
                            cacheDir, "naive_" + SystemClock.elapsedRealtime() + ".json"
                        )

                        configFile.parentFile?.mkdirs()
                        configFile.writeText(config)
                        cacheFiles.add(configFile)

                        val envMap = mutableMapOf<String, String>()

                        if (bean.certificates.isNotBlank()) {
                            val certFile = File(
                                cacheDir, "naive_" + SystemClock.elapsedRealtime() + ".crt"
                            )

                            certFile.parentFile?.mkdirs()
                            certFile.writeText(bean.certificates)
                            cacheFiles.add(certFile)

                            envMap["SSL_CERT_FILE"] = certFile.absolutePath
                        }

                        val commands = mutableListOf(
                            initPlugin("naive-plugin").path, configFile.absolutePath
                        )

                        processes.start(commands, envMap)
                    }

                    bean is HysteriaBean -> {
                        val configFile = File(
                            cacheDir, "hysteria_" + SystemClock.elapsedRealtime() + ".json"
                        )

                        configFile.parentFile?.mkdirs()
                        configFile.writeText(config)
                        cacheFiles.add(configFile)

                        val commands = mutableListOf(
                            initPlugin("hysteria-plugin").path,
                            "--no-check",
                            "--config",
                            configFile.absolutePath,
                            "--log-level",
                            if (DataStore.logLevel > 0) "trace" else "warn",
                            "client"
                        )

                        if (bean.protocol == HysteriaBean.PROTOCOL_FAKETCP) {
                            commands.addAll(0, listOf("su", "-c"))
                        }

                        processes.start(commands)
                    }
                }
            }
        }

    }

    @Suppress("EXPERIMENTAL_API_USAGE")
    override fun close() {
        for (instance in externalInstances.values) {
            runCatching {
                instance.close()
            }
        }

        cacheFiles.removeAll { it.delete(); true }

        if (::processes.isInitialized) processes.close(GlobalScope + Dispatchers.IO)

        if (::box.isInitialized) {
            box.close()
        }
    }

    private suspend fun waitUntilOpen(port: Int) {
        val deadline = SystemClock.elapsedRealtime() + 8_000
        var last: Exception? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            coroutineContext.ensureActive()
            if (probe(port)) return
            last = lastProbe
            delay(80)
        }
        error("mihomo не открыл порт $port${last?.message?.let { ": $it" } ?: ""}")
    }

    private fun waitUntilOpenBlocking(port: Int) {
        val deadline = SystemClock.elapsedRealtime() + 8_000
        var last: Exception? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            if (probe(port)) return
            last = lastProbe
            Thread.sleep(80)
        }
        error("mihomo не открыл порт $port${last?.message?.let { ": $it" } ?: ""}")
    }

    private var lastProbe: Exception? = null

    private fun probe(port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(LOCALHOST, port), 200) }
        true
    } catch (e: Exception) {
        lastProbe = e
        false
    }

}