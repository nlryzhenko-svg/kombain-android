package io.nekohasekai.sagernet.ui

import android.Manifest.permission.POST_NOTIFICATIONS
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.core.view.GravityCompat
import android.os.RemoteException
import android.view.KeyEvent
import android.view.MenuItem
import androidx.activity.addCallback
import androidx.annotation.IdRes
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceDataStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.navigation.NavigationView
import com.google.android.material.snackbar.Snackbar
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.GroupType
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.aidl.ISagerNetService
import io.nekohasekai.sagernet.aidl.SpeedDisplayData
import io.nekohasekai.sagernet.aidl.TrafficData
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.SagerConnection
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupManager
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SubscriptionBean
import io.nekohasekai.sagernet.database.preference.OnPreferenceDataStoreChangeListener
import io.nekohasekai.sagernet.databinding.LayoutMainBinding
import io.nekohasekai.sagernet.fmt.AbstractBean
import io.nekohasekai.sagernet.fmt.KryoConverters
import io.nekohasekai.sagernet.fmt.PluginEntry
import io.nekohasekai.sagernet.group.GroupInterfaceAdapter
import io.nekohasekai.sagernet.group.GroupUpdater
import io.nekohasekai.sagernet.ktx.alert
import io.nekohasekai.sagernet.ktx.isPlay
import io.nekohasekai.sagernet.ktx.isPreview
import io.nekohasekai.sagernet.ktx.launchCustomTab
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.parseProxies
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import moe.matsuri.nb4a.utils.Util

class MainActivity : ThemedActivity(),
    SagerConnection.Callback,
    OnPreferenceDataStoreChangeListener,
    NavigationView.OnNavigationItemSelectedListener {

    lateinit var binding: LayoutMainBinding
    lateinit var navigation: NavigationView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // «только заблокированное»: prepare the lists in the background (building the config must not wait for it)
        if (io.nekohasekai.sagernet.kombain.BlockedLists.enabled && !io.nekohasekai.sagernet.kombain.BlockedLists.ready()) {
            runOnDefaultDispatcher { runCatching { io.nekohasekai.sagernet.kombain.BlockedLists.ensure() } }
        }

        binding = LayoutMainBinding.inflate(layoutInflater)
        binding.fab.initProgress(binding.fabProgress)
        if (themeResId !in intArrayOf(
                R.style.Theme_SagerNet_Black
            )
        ) {
            navigation = binding.navView
            binding.drawerLayout.removeView(binding.navViewBlack)
        } else {
            navigation = binding.navViewBlack
            binding.drawerLayout.removeView(binding.navView)
        }
        navigation.setNavigationItemSelectedListener(this)

        // Kombain bottom navigation
        binding.bottomNav.setOnItemSelectedListener { item ->
            if (syncingBottomNav) return@setOnItemSelectedListener true
            if (item.itemId == R.id.nav_more) {
                MoreSheet.show(this)
                false
            } else {
                displayFragmentWithId(item.itemId)
            }
        }
        binding.bottomNav.setOnItemReselectedListener { if (it.itemId == R.id.nav_more) MoreSheet.show(this) }
        // Kombain: no side drawer — everything lives in the bottom bar and the «Ещё» sheet
        binding.drawerLayout.setDrawerLockMode(androidx.drawerlayout.widget.DrawerLayout.LOCK_MODE_LOCKED_CLOSED)

        if (savedInstanceState == null) {
            displayFragmentWithId(R.id.nav_configuration)
        }
        onBackPressedDispatcher.addCallback {
            val current = supportFragmentManager.findFragmentById(R.id.fragment_holder)
            if (current is ConfigurationFragment) {
                moveTaskToBack(true)
            } else if (current is ServerWizardFragment) {
                displayFragment(MyServersFragment())
            } else if (current is HelpFragment || current is SettingsFragment) {
                // help and advanced settings are opened from Kombain settings
                displayFragmentWithId(R.id.nav_settings)
            } else {
                displayFragmentWithId(R.id.nav_configuration)
            }
        }

        binding.fab.setOnClickListener { toggleService() }
        binding.stats.setOnClickListener { if (DataStore.serviceState.connected) binding.stats.testConnection() }

        setContentView(binding.root)
        changeState(BaseService.State.Idle)
        connection.connect(this, this)
        DataStore.configurationStore.registerChangeListener(this)
        GroupManager.userInterface = GroupInterfaceAdapter(this)

        if (intent?.action == Intent.ACTION_VIEW || intent?.getStringExtra("kombain_open") != null) {
            onNewIntent(intent)
        } else if (io.nekohasekai.sagernet.kombain.Updater.due()) {
            UpdateDialog.check(this, manual = false)
        }
        if (savedInstanceState == null) runOnDefaultDispatcher { io.nekohasekai.sagernet.kombain.Updater.cleanup() }

        refreshNavMenu(DataStore.enableClashAPI)

        // sdk 33 notification
        if (Build.VERSION.SDK_INT >= 33) {
            val checkPermission =
                ContextCompat.checkSelfPermission(this@MainActivity, POST_NOTIFICATIONS)
            if (checkPermission != PackageManager.PERMISSION_GRANTED) {
                //动态申请
                ActivityCompat.requestPermissions(
                    this@MainActivity, arrayOf(POST_NOTIFICATIONS), 0
                )
            }
        }

        if (isPreview) {
            MaterialAlertDialogBuilder(this)
                .setTitle(BuildConfig.PRE_VERSION_NAME)
                .setMessage(R.string.preview_version_hint)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    fun refreshNavMenu(clashApi: Boolean) {
        if (::navigation.isInitialized) {
            navigation.menu.findItem(R.id.nav_traffic)?.isVisible = clashApi
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getStringExtra("kombain_open") == "update") {
            intent.removeExtra("kombain_open")
            UpdateDialog.check(this, manual = true)
            return
        }
        if (intent.getStringExtra("kombain_open") == "servers") {
            intent.removeExtra("kombain_open")
            displayFragment(MyServersFragment())
            markMore()
            return
        }

        val uri = intent.data ?: return

        runOnDefaultDispatcher {
            if (uri.scheme == "sn" && uri.host == "subscription" || uri.scheme == "clash") {
                importSubscription(uri)
            } else {
                importProfile(uri)
            }
        }
    }

    fun urlTest(): Int {
        if (!DataStore.serviceState.connected || connection.service == null) {
            error("not started")
        }
        return connection.service!!.urlTest()
    }

    suspend fun importSubscription(uri: Uri) {
        val group: ProxyGroup

        val url = uri.getQueryParameter("url")
        if (!url.isNullOrBlank()) {
            group = ProxyGroup(type = GroupType.SUBSCRIPTION)
            val subscription = SubscriptionBean()
            group.subscription = subscription

            // cleartext format
            subscription.link = url
            group.name = uri.getQueryParameter("name")
        } else {
            val data = uri.encodedQuery.takeIf { !it.isNullOrBlank() } ?: return
            try {
                group = KryoConverters.deserialize(
                    ProxyGroup().apply { export = true }, Util.zlibDecompress(Util.b64Decode(data))
                ).apply {
                    export = false
                }
            } catch (e: Exception) {
                onMainDispatcher {
                    alert(e.readableMessage).show()
                }
                return
            }
        }

        val name = group.name.takeIf { !it.isNullOrBlank() } ?: group.subscription?.link
        ?: group.subscription?.token
        if (name.isNullOrBlank()) return

        group.name = group.name.takeIf { !it.isNullOrBlank() }
            ?: ("Subscription #" + System.currentTimeMillis())

        onMainDispatcher {

            displayFragmentWithId(R.id.nav_group)

            MaterialAlertDialogBuilder(this@MainActivity).setTitle(R.string.subscription_import)
                .setMessage(getString(R.string.subscription_import_message, name))
                .setPositiveButton(R.string.yes) { _, _ ->
                    runOnDefaultDispatcher {
                        finishImportSubscription(group)
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()

        }

    }

    private suspend fun finishImportSubscription(subscription: ProxyGroup) {
        GroupManager.createGroup(subscription)
        GroupUpdater.startUpdate(subscription, true)
    }

    suspend fun importProfile(uri: Uri) {
        val profile = try {
            parseProxies(uri.toString()).getOrNull(0) ?: error(getString(R.string.no_proxies_found))
        } catch (e: Exception) {
            onMainDispatcher {
                alert(e.readableMessage).show()
            }
            return
        }

        onMainDispatcher {
            MaterialAlertDialogBuilder(this@MainActivity).setTitle(R.string.profile_import)
                .setMessage(getString(R.string.profile_import_message, profile.displayName()))
                .setPositiveButton(R.string.yes) { _, _ ->
                    runOnDefaultDispatcher {
                        finishImportProfile(profile)
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

    }

    private suspend fun finishImportProfile(profile: AbstractBean) {
        val targetId = DataStore.selectedGroupForImport()

        ProfileManager.createProfile(targetId, profile)

        onMainDispatcher {
            displayFragmentWithId(R.id.nav_configuration)

            snackbar(resources.getQuantityString(R.plurals.added, 1, 1)).show()
        }
    }

    override fun missingPlugin(profileName: String, pluginName: String) {
        val pluginEntity = PluginEntry.find(pluginName)

        // unknown exe or neko plugin
        if (pluginEntity == null) {
            snackbar(getString(R.string.plugin_unknown, pluginName)).show()
            return
        }

        // official exe

        MaterialAlertDialogBuilder(this).setTitle(R.string.missing_plugin)
            .setMessage(
                getString(
                    R.string.profile_requiring_plugin, profileName, pluginEntity.displayName
                )
            )
            .setPositiveButton(R.string.action_download) { _, _ ->
                showDownloadDialog(pluginEntity)
            }
            .setNeutralButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.action_learn_more) { _, _ ->
                launchCustomTab("https://matsuridayo.github.io/nb4a-plugin/")
            }
            .show()
    }

    private fun showDownloadDialog(pluginEntry: PluginEntry) {
        var index = 0
        var playIndex = -1
        var fdroidIndex = -1

        val items = mutableListOf<String>()
        if (pluginEntry.downloadSource.playStore) {
            items.add(getString(R.string.install_from_play_store))
            playIndex = index++
        }
        if (pluginEntry.downloadSource.fdroid) {
            items.add(getString(R.string.install_from_fdroid))
            fdroidIndex = index++
        }

        items.add(getString(R.string.download))
        val downloadIndex = index

        MaterialAlertDialogBuilder(this).setTitle(pluginEntry.name)
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    playIndex -> launchCustomTab("https://play.google.com/store/apps/details?id=${pluginEntry.packageName}")
                    fdroidIndex -> launchCustomTab("https://f-droid.org/packages/${pluginEntry.packageName}/")
                    downloadIndex -> launchCustomTab(pluginEntry.downloadSource.downloadLink)
                }
            }
            .show()
    }

    override fun onNavigationItemSelected(item: MenuItem): Boolean {
        if (item.isChecked) binding.drawerLayout.closeDrawers() else {
            return displayFragmentWithId(item.itemId)
        }
        return true
    }


    @SuppressLint("CommitTransaction")
    fun displayFragment(fragment: ToolbarFragment) {
        binding.stats.allowShow = false
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_holder, fragment)
            .commitAllowingStateLoss()
        binding.drawerLayout.closeDrawers()
    }

    fun displayFragmentWithId(@IdRes id: Int): Boolean {
        when (id) {
            R.id.nav_configuration -> {
                displayFragment(ConfigurationFragment())
            }

            R.id.nav_group -> displayFragment(GroupFragment())
            R.id.nav_hotspot -> displayFragment(HotspotFragment())
            R.id.nav_route -> displayFragment(RouteFragment())
            R.id.nav_settings -> displayFragment(KombainSettingsFragment())
            R.id.nav_traffic -> displayFragment(WebviewFragment())
            R.id.nav_tools -> displayFragment(ToolsFragment())
            R.id.nav_logcat -> displayFragment(LogcatFragment())

            R.id.nav_about -> displayFragment(AboutFragment())
            R.id.nav_help -> displayFragment(HelpFragment())
            R.id.nav_my_servers -> displayFragment(MyServersFragment())

            else -> return false
        }
        navigation.menu.findItem(id)?.isChecked = true
        if (binding.bottomNav.menu.findItem(id) != null && binding.bottomNav.selectedItemId != id) {
            syncingBottomNav = true
            binding.bottomNav.selectedItemId = id
            syncingBottomNav = false
        } else if (binding.bottomNav.menu.findItem(id) == null) {
            // a drawer-only screen: highlight "Ещё"
            syncingBottomNav = true
            binding.bottomNav.menu.findItem(R.id.nav_more)?.isChecked = true
            syncingBottomNav = false
        }
        return true
    }

    private var syncingBottomNav = false

    /** Highlights «Ещё» for screens opened from the sheet. */
    fun markMore() {
        syncingBottomNav = true
        binding.bottomNav.menu.findItem(R.id.nav_more)?.isChecked = true
        syncingBottomNav = false
    }
    var statusCard: StatusCardController? = null

    private var autoPicking = false
    private var shownSelected = 0L

    /** Own server with a subscription: fetch the current ports/keys first if the copy is a few hours old. */
    private suspend fun refreshOwnSubscription() {
        val profile = runCatching { ProfileManager.getProfile(DataStore.selectedProxy) }.getOrNull() ?: return
        val group = SagerDatabase.groupDao.getById(profile.groupId) ?: return
        val sub = group.subscription ?: return
        if (!sub.link.orEmpty().contains("#kbpin=")) return
        if (System.currentTimeMillis() / 1000 - (sub.lastUpdated ?: 0) < 3 * 3600) return
        kotlinx.coroutines.withTimeoutOrNull(10_000) {
            runCatching { io.nekohasekai.sagernet.group.GroupUpdater.executeUpdate(group, false) }
        }
    }

    /** «Умный выбор протокола»: the profile of this server that worked on the current network last time. */
    /** True when this network has a remembered profile (now selected). */
    private suspend fun applyNetMemory(): Boolean {
        val current = DataStore.selectedProxy
        val net = io.nekohasekai.sagernet.kombain.NetMemory.current() ?: return false
        val id = io.nekohasekai.sagernet.kombain.NetMemory.recall(current, net) ?: return false
        if (id == current) return true
        val p = SagerDatabase.proxyDao.getById(id) ?: return false
        DataStore.selectedProxy = id
        ProfileManager.postUpdate(current)
        ProfileManager.postUpdate(id)
        onMainDispatcher { snackbar(getString(R.string.kb_smart_pick, net.label, p.displayName())).show() }
        return true
    }

    fun toggleService() {
        if (DataStore.serviceState.canStop) {
            SagerNet.stopService()
            return
        }
        if (!DataStore.kbSmartProto) {
            runOnDefaultDispatcher {
                refreshOwnSubscription()
                onMainDispatcher { connect.launch(null) }
            }
            return
        }
        // «Умный выбор»: what worked on this network before; on a new network — test the group once
        if (autoPicking) return
        autoPicking = true
        statusCard?.setSearching(true)
        runOnDefaultDispatcher {
            refreshOwnSubscription()
            if (applyNetMemory()) {
                onMainDispatcher {
                    autoPicking = false
                    statusCard?.setSearching(false)
                    statusCard?.refreshProfile()
                    connect.launch(null)
                }
                return@runOnDefaultDispatcher
            }
            val currentId = DataStore.selectedProxy
            val profiles = io.nekohasekai.sagernet.kombain.AutoPick.groupOf(currentId)
            val current = profiles.filter { it.id == currentId }
            val first = runCatching {
                io.nekohasekai.sagernet.kombain.AutoPick.test(
                    if (current.isNotEmpty()) current else profiles.take(1),
                    concurrent = 1, pauseMs = 0, stopAfterAlive = 1,
                )
            }.getOrNull()
            var chosen = first?.let { io.nekohasekai.sagernet.kombain.AutoPick.choose(it, currentId) }
            if (chosen == null && profiles.size > 1) {
                val rest = profiles.filter { it.id != currentId }.take(2)
                val second = runCatching {
                    io.nekohasekai.sagernet.kombain.AutoPick.test(
                        rest, concurrent = 1, pauseMs = 800, stopAfterAlive = 1,
                    )
                }.getOrNull()
                chosen = second?.let { io.nekohasekai.sagernet.kombain.AutoPick.choose(it, currentId) }
            }
            if (chosen != null && chosen.id != currentId) {
                DataStore.selectedProxy = chosen.id
                ProfileManager.postUpdate(currentId)
                ProfileManager.postUpdate(chosen.id)
            }
            onMainDispatcher {
                autoPicking = false
                statusCard?.setSearching(false)
                statusCard?.refreshProfile()
                if (chosen == null && profiles.size > 1) snackbar(getString(R.string.kb_auto_none)).show()
                connect.launch(null)
            }
        }
    }

    /** The VPN process may have moved to another server (watchdog / auto) — refresh highlights. */
    private fun syncSelection() {
        runOnDefaultDispatcher {
            val now = DataStore.selectedProxy
            val old = shownSelected
            shownSelected = now
            if (old != 0L && old != now) {
                runCatching {
                    ProfileManager.postUpdate(old)
                    ProfileManager.postUpdate(now)
                }
            }
        }
    }

    private fun changeState(
        state: BaseService.State,
        msg: String? = null,
        animate: Boolean = false,
    ) {
        DataStore.serviceState = state

        binding.fab.changeState(state, DataStore.serviceState, animate)
        binding.stats.changeState(state)
        binding.fab.visibility = View.GONE
        binding.stats.visibility = View.GONE
        statusCard?.onState(state)
        if (state == BaseService.State.Connected || state == BaseService.State.Stopped) syncSelection()
        if (msg != null) snackbar(getString(R.string.vpn_error, msg)).show()
    }

    override fun snackbarInternal(text: CharSequence): Snackbar {
        return Snackbar.make(binding.coordinator, text, Snackbar.LENGTH_LONG).apply {
            anchorView = binding.bottomNav
            setBackgroundTint(androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.kombain_card))
            setTextColor(androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.kombain_on_card))
            setActionTextColor(androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.kombain_on_card))
            // TODO
        }
    }

    override fun stateChanged(state: BaseService.State, profileName: String?, msg: String?) {
        changeState(state, msg, true)
    }

    val connection = SagerConnection(SagerConnection.CONNECTION_ID_MAIN_ACTIVITY_FOREGROUND, true)
    override fun onServiceConnected(service: ISagerNetService) = changeState(
        try {
            BaseService.State.values()[service.state]
        } catch (_: RemoteException) {
            BaseService.State.Idle
        }
    )

    override fun onServiceDisconnected() = changeState(BaseService.State.Idle)
    override fun onBinderDied() {
        connection.disconnect(this)
        connection.connect(this, this)
    }

    private val connect = registerForActivityResult(VpnRequestActivity.StartService()) {
        if (it) snackbar(R.string.vpn_permission_denied).show()
    }

    // may NOT called when app is in background
    // ONLY do UI update here, write DB in bg process
    override fun cbSpeedUpdate(stats: SpeedDisplayData) {
        binding.stats.updateSpeed(stats.txRateProxy, stats.rxRateProxy)
        statusCard?.onSpeed(stats.txRateProxy, stats.rxRateProxy)
    }

    override fun cbTrafficUpdate(data: TrafficData) {
        runOnDefaultDispatcher {
            ProfileManager.postUpdate(data)
        }
    }

    override fun cbSelectorUpdate(id: Long) {
        val old = DataStore.selectedProxy
        DataStore.selectedProxy = id
        DataStore.currentProfile = id
        runOnDefaultDispatcher {
            ProfileManager.postUpdate(old, true)
            ProfileManager.postUpdate(id, true)
        }
    }

    override fun onPreferenceDataStoreChanged(store: PreferenceDataStore, key: String) {
        when (key) {
            Key.SERVICE_MODE -> onBinderDied()
            Key.PROFILE_ID, Key.PROFILE_CURRENT -> statusCard?.refreshProfile()
            Key.PROXY_APPS, Key.BYPASS_MODE, Key.INDIVIDUAL -> {
                if (DataStore.serviceState.canStop) {
                    snackbar(getString(R.string.need_reload)).setAction(R.string.apply) {
                        SagerNet.reloadService()
                    }.show()
                }
            }
        }
    }

    override fun onStart() {
        connection.updateConnectionId(SagerConnection.CONNECTION_ID_MAIN_ACTIVITY_FOREGROUND)
        super.onStart()
        io.nekohasekai.sagernet.kombain.Deployer.hostKeyApproval = { node, fingerprint, answer ->
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Проверка SSH-ключа")
                .setMessage(
                    "Подключение к ${node.host}:${node.sshPort}.\n\n" +
                    "Отпечаток ключа (OpenSSH SHA256):\n$fingerprint\n\n" +
                    "Сверьте его с отпечатком в панели хостера — строка вида SHA256:…. " +
                    "Подтверждайте только при полном совпадении. Пароль не отправляется, пока вы не подтвердите. " +
                    "Если ключ уже сохранялся в старом формате MD5, подтвердите SHA256 один раз заново."
                )
                .setPositiveButton("Проверил, доверять") { _, _ -> answer(true) }
                .setNegativeButton("Отклонить") { _, _ -> answer(false) }
                .setOnCancelListener { answer(false) }
                .show()
        }
        io.nekohasekai.sagernet.kombain.AppLock.check(this)
    }

    override fun onStop() {
        io.nekohasekai.sagernet.kombain.Deployer.hostKeyApproval = null
        connection.updateConnectionId(SagerConnection.CONNECTION_ID_MAIN_ACTIVITY_BACKGROUND)
        io.nekohasekai.sagernet.kombain.AppLock.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        GroupManager.userInterface = null
        DataStore.configurationStore.unregisterChangeListener(this)
        connection.disconnect(this)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (super.onKeyDown(keyCode, event)) return true
                binding.drawerLayout.open()
                navigation.requestFocus()
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (binding.drawerLayout.isOpen) {
                    binding.drawerLayout.close()
                    return true
                }
            }
        }

        if (super.onKeyDown(keyCode, event)) return true
        if (binding.drawerLayout.isOpen) return false

        val fragment =
            supportFragmentManager.findFragmentById(R.id.fragment_holder) as? ToolbarFragment
        return fragment != null && fragment.onKeyDown(keyCode, event)
    }

}
