#!/bin/sh
set -eu
cd "$(dirname "$0")"

if [ -z "${IOS_SDK:-}" ]; then
    IOS_SDK=$(xcrun --sdk iphoneos --show-sdk-path)
fi
if [ -z "${CLANG:-}" ]; then
    CLANG=$(command -v clang)
fi

build=build
diagnostics=0
sources="ZVLegacyClient main"
probe_host=${UA_PROBE_HOST:-}
if [ "${DIAGNOSTICS:-0}" = 1 ]; then
    build=build/diagnostics
    diagnostics=1
fi
if [ -n "$probe_host" ]; then
    case "$probe_host" in
        *[!0-9.]*) exit 2 ;;
    esac
    build=build/ua-probe
    sources=UAProbe
fi
app=$build/Payload/SenkoFlower.app
mkdir -p "$app"
set -- -target armv7-apple-ios5.0 -isysroot "$IOS_SDK"
for source in $sources; do
    "$CLANG" "$@" -DZV_NETWORK_DIAGNOSTICS="$diagnostics" "-DSENKO_PROBE_HOST=@\"$probe_host\"" -fobjc-arc -Os -Wall -Werror=unguarded-availability -c "$source.m" -o "$build/$source.o"
done
if [ -n "${APPLE_LD:-}" ]; then
    set -- "$@" "--ld-path=$APPLE_LD" -mlinker-version=136
fi
if [ -n "$probe_host" ]; then
    "$CLANG" "$@" "$build/UAProbe.o" -framework Foundation -framework UIKit -framework CoreGraphics -o "$app/SenkoFlower"
else
    "$CLANG" "$@" "$build/ZVLegacyClient.o" "$build/main.o" -framework Foundation -framework UIKit -framework CoreGraphics -framework AVFoundation -o "$app/SenkoFlower"
    cp ../src/main/resources/zvuk-operations.json "$app/operations.json"
fi
cp Info.plist "$app/Info.plist"
python3 - "$build" "$probe_host" <<'PY'
import ipaddress
import plistlib
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

build = Path(sys.argv[1])
app = build / "Payload" / "SenkoFlower.app"
files = ["Info.plist", "SenkoFlower"]
if sys.argv[2]:
    host = ipaddress.IPv4Address(sys.argv[2])
    if not any(host in ipaddress.IPv4Network(network)
               for network in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")):
        raise ValueError("UA_PROBE_HOST must be a private IPv4 address")
    plist = app / "Info.plist"
    config = plistlib.loads(plist.read_bytes())
    config["CFBundleIdentifier"] += ".uaprobe"
    plist.write_bytes(plistlib.dumps(config))
else:
    files.append("operations.json")
with ZipFile(build / "SenkoFlower-unsigned.ipa", "w", ZIP_DEFLATED) as ipa:
    for name in files:
        file = app / name
        ipa.write(file, file.relative_to(build))
PY
printf '%s\n' "$build/SenkoFlower-unsigned.ipa"
