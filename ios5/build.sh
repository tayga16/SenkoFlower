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
fixture=0
sources="ZVLegacyClient SenkoSettingsViewController main"
probe_host=${UA_PROBE_HOST:-}
if [ "${DIAGNOSTICS:-0}" = 1 ]; then
    build=build/diagnostics
    diagnostics=1
fi
if [ "${UI_FIXTURE:-0}" = 1 ] && [ -z "$probe_host" ]; then
    build=build/ui-fixture
    fixture=1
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
    "$CLANG" "$@" -DZV_NETWORK_DIAGNOSTICS="$diagnostics" -DSENKO_UI_FIXTURE="$fixture" "-DSENKO_PROBE_HOST=@\"$probe_host\"" -fobjc-arc -Os -Wall -Werror=unguarded-availability -Werror=unguarded-availability-new -c "$source.m" -o "$build/$source.o"
done
if [ -n "${APPLE_LD:-}" ]; then
    set -- "$@" "--ld-path=$APPLE_LD" -mlinker-version=136
fi
if [ -n "$probe_host" ]; then
    "$CLANG" "$@" "$build/UAProbe.o" -framework Foundation -framework UIKit -framework CoreGraphics -o "$app/SenkoFlower"
else
    "$CLANG" "$@" "$build/ZVLegacyClient.o" "$build/SenkoSettingsViewController.o" "$build/main.o" -framework Foundation -framework UIKit -framework CoreGraphics -framework AVFoundation -framework CoreMedia -framework Security -o "$app/SenkoFlower"
    cp ../src/main/resources/zvuk-operations.json "$app/operations.json"
fi
cp Info.plist "$app/Info.plist"
kind=unsigned
if [ -n "${LDID:-}" ]; then
    "$LDID" "-S${LDID_ENTITLEMENTS:-}" "$app/SenkoFlower"
    if [ -n "${MEOW:-}" ]; then
        "$MEOW" verify-sign "$app/SenkoFlower" --ldid "$LDID"
    fi
    kind=adhoc
fi
ipa_path="$build/SenkoFlower-$kind.ipa"
"${PYTHON:-python3}" - "$build" "$probe_host" "$ipa_path" "$fixture" "$diagnostics" <<'PY'
import ipaddress
import plistlib
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

build = Path(sys.argv[1])
app = build / "Payload" / "SenkoFlower.app"
files = ["Info.plist", "SenkoFlower"]
plist = app / "Info.plist"
if sys.argv[2]:
    host = ipaddress.IPv4Address(sys.argv[2])
    if not any(host in ipaddress.IPv4Network(network)
               for network in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")):
        raise ValueError("UA_PROBE_HOST must be a private IPv4 address")
    config = plistlib.loads(plist.read_bytes())
    config["CFBundleIdentifier"] += ".uaprobe"
    plist.write_bytes(plistlib.dumps(config))
else:
    files.append("operations.json")
    assets = Path("build/local-assets")
    icons = ["Icon.png", "Icon@2x.png", "Icon-72.png", "Icon-72@2x.png"]
    local_icons = [name for name in icons if (assets / name).is_file()]
    fixture = sys.argv[4] == "1"
    file_sharing = sys.argv[5] == "1" and not fixture
    if local_icons or fixture or file_sharing:
        config = plistlib.loads(plist.read_bytes())
        if local_icons:
            config["CFBundleIconFiles"] = local_icons
            config["UIPrerenderedIcon"] = True
        if fixture:
            config["CFBundleIdentifier"] += ".uifixture"
            config["CFBundleDisplayName"] = "Senko UI Test"
        if file_sharing:
            config["UIFileSharingEnabled"] = True
        plist.write_bytes(plistlib.dumps(config))
    for asset in ["CubeNet.png", *local_icons]:
        source = assets / asset
        if source.is_file():
            (app / asset).write_bytes(source.read_bytes())
            files.append(asset)
with ZipFile(sys.argv[3], "w") as ipa:
    for name in files:
        file = app / name
        entry = ZipInfo.from_file(file, file.relative_to(build))
        entry.create_system = 3
        entry.external_attr = (0o100755 if name == "SenkoFlower" else 0o100644) << 16
        ipa.writestr(entry, file.read_bytes(), compress_type=ZIP_DEFLATED)
PY
printf '%s\n' "$ipa_path"
