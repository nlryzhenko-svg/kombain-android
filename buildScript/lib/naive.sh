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

if command -v gh >/dev/null 2>&1; then
  if [[ -z "$tag" ]]; then
    tag=$(gh release view -R klzgrad/naiveproxy --json tagName -q .tagName)
  fi
  echo "NaiveProxy $tag"
  gh release download "$tag" -R klzgrad/naiveproxy -p '*plugin*.apk' -D "$workdir"
else
  api=https://api.github.com/repos/klzgrad/naiveproxy/releases/latest
  [[ -n "$tag" ]] && api=https://api.github.com/repos/klzgrad/naiveproxy/releases/tags/$tag
  echo "NaiveProxy via $api"
  curl -fsSL -H "Accept: application/vnd.github+json" -H "User-Agent: DAK" "$api" -o "$workdir/release.json"
  python3 - "$workdir" <<'PY'
import json, os, sys, urllib.request
work = sys.argv[1]
rel = json.load(open(os.path.join(work, "release.json")))
for asset in rel.get("assets", []):
    name = asset["name"]
    if "plugin" in name and name.endswith(".apk"):
        dest = os.path.join(work, name)
        urllib.request.urlretrieve(asset["browser_download_url"], dest)
        print("downloaded", name)
PY
fi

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
