#!/bin/sh
set -eu
cd "$(dirname "$0")"

if [ -z "${IOS_SDK:-}" ]; then
    IOS_SDK=$(xcrun --sdk iphoneos --show-sdk-path)
fi
if [ -z "${CLANG:-}" ]; then
    CLANG=$(command -v clang)
fi

app=build/Payload/SenkoFlower.app
mkdir -p "$app"
set -- -target armv7-apple-ios5.0 -isysroot "$IOS_SDK"
for source in ZVLegacyClient main; do
    "$CLANG" "$@" -fobjc-arc -Os -Wall -Werror=unguarded-availability -c "$source.m" -o "build/$source.o"
done
if [ -n "${APPLE_LD:-}" ]; then
    set -- "$@" "--ld-path=$APPLE_LD" -mlinker-version=136
fi
"$CLANG" "$@" build/ZVLegacyClient.o build/main.o -framework Foundation -framework UIKit -framework CoreGraphics -framework AVFoundation -o "$app/SenkoFlower"
cp Info.plist "$app/Info.plist"
cp ../src/main/resources/zvuk-operations.json "$app/operations.json"
python3 - <<'PY'
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

build = Path("build")
app = build / "Payload" / "SenkoFlower.app"
with ZipFile(build / "SenkoFlower-unsigned.ipa", "w", ZIP_DEFLATED) as ipa:
    for name in ("Info.plist", "SenkoFlower", "operations.json"):
        file = app / name
        ipa.write(file, file.relative_to(build))
PY
printf '%s\n' 'build/SenkoFlower-unsigned.ipa'
