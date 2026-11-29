#!/usr/bin/env bash
# Download official NaiveProxy Android plugin binaries into app/executableSo/<abi>/libnaive.so.
# CI calls this before assembling the APK. Already-present libraries are left as they are.
set -euo pipefail
cd "$(dirname "$0")/../.."

need=(arm64-v8a armeabi-v7a x86_64)
missing=0
for abi in "${need[@]}"; do
  [[ -s "app/executableSo/$abi/libnaive.so" ]] || missing=1
done
if [[ "$missing" == "0" ]]; then
  echo "libnaive.so already present"
  exit 0
fi

tag=""
if [[ -f buildScript/naive-version.txt ]]; then
  tag=$(tr -d '[:space:]' < buildScript/naive-version.txt)
fi

workdir=$(mktemp -d)
trap 'rm -rf "$workdir"' EXIT

# GitHub Actions has `gh` but it exits 4 unless GH_TOKEN is set. Use the API with curl
# and the token when the workflow provides one (public release, contents: read is enough).
token="${GH_TOKEN:-${GITHUB_TOKEN:-}}"
auth=()
if [[ -n "$token" ]]; then
  auth=(-H "Authorization: Bearer $token")
fi
if [[ -n "$tag" ]]; then
  api="https://api.github.com/repos/klzgrad/naiveproxy/releases/tags/${tag}"
else
  api="https://api.github.com/repos/klzgrad/naiveproxy/releases/latest"
fi
echo "NaiveProxy via $api"
curl -fsSL "${auth[@]}" -H "Accept: application/vnd.github+json" -H "User-Agent: DAK" "$api" -o "$workdir/release.json"
python3 - "$workdir" <<'PY'
import json, os, sys
work = sys.argv[1]
rel = json.load(open(os.path.join(work, "release.json")))
print(rel.get("tag_name", ""))
with open(os.path.join(work, "assets.txt"), "w") as out:
    for asset in rel.get("assets", []):
        name = asset["name"]
        if "plugin" in name and name.endswith(".apk"):
            out.write(asset["browser_download_url"] + "\t" + name + "\n")
PY
while IFS=$'\t' read -r url name; do
  [[ -n "$url" ]] || continue
  echo "download $name"
  curl -fL --retry 5 --retry-delay 2 "${auth[@]}" -A DAK -o "$workdir/$name" "$url"
done < "$workdir/assets.txt"

found=0
shopt -s nullglob
for f in "$workdir"/*.apk; do
  for abi in "${need[@]}"; do
    if unzip -l "$f" "lib/$abi/libnaive.so" >/dev/null 2>&1; then
      mkdir -p "app/executableSo/$abi"
      unzip -o -j "$f" "lib/$abi/libnaive.so" -d "app/executableSo/$abi" >/dev/null
      found=1
      echo "libnaive.so -> app/executableSo/$abi"
    fi
  done
done

[[ "$found" == "1" ]] || { echo "::error::в релизе NaiveProxy нет libnaive.so" >&2; exit 1; }
for abi in "${need[@]}"; do
  [[ -s "app/executableSo/$abi/libnaive.so" ]] || { echo "::error::нет libnaive.so для $abi" >&2; exit 1; }
done
