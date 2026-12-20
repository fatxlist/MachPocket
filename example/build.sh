#!/bin/bash
set -eu
mkdir -p build/assets
${CLANG:-clang-19} -target arm64-apple-ios15 -fno-stack-protector -O2 -ffreestanding -c example/Orbit.c -o build/Orbit.o
${LD64:-ld64.lld-19} -arch arm64 -platform_version ios 15.0 15.0 -fixup_chains -Lexample -lSystem -adhoc_codesign -o build/Orbit build/Orbit.o
python3 - <<'PY'
import plistlib,zipfile
with zipfile.ZipFile("build/assets/Orbit.ipa","w",zipfile.ZIP_DEFLATED) as z:
 z.write("build/Orbit","Payload/Orbit.app/Orbit")
 z.writestr("Payload/Orbit.app/Info.plist",plistlib.dumps(dict(CFBundleExecutable="Orbit",CFBundleIdentifier="dev.machpocket.orbit",CFBundlePackageType="APPL",CFBundleName="Orbit",CFBundleVersion="1",MinimumOSVersion="15.0")))
PY
