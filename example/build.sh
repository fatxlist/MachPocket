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

# Link-time declarations only. No Apple SDK or dylibs are packaged.
python3 - <<'PY'
from pathlib import Path
for name,path,exports in [
    ('objc','/usr/lib/libobjc.A.dylib','_objc_msgSend _objc_allocateClassPair _objc_registerClassPair _class_addMethod'),
    ('Foundation','/System/Library/Frameworks/Foundation.framework/Foundation','_OBJC_CLASS_$_NSObject _OBJC_CLASS_$_NSString _OBJC_CLASS_$_NSArray _OBJC_CLASS_$_NSDictionary'),
    ('UIKit','/System/Library/Frameworks/UIKit.framework/UIKit','_OBJC_CLASS_$_UIWindow _OBJC_CLASS_$_UILabel _OBJC_CLASS_$_UIImage _OBJC_CLASS_$_UIImageView _OBJC_CLASS_$_UIButton')]:
    Path('build/lib'+name+'.tbd').write_text("""--- !tapi-tbd
tbd-version: 4
targets: [ arm64-ios ]
install-name: '%s'
exports:
  - targets: [ arm64-ios ]
    symbols: [ %s ]
...
"""%(path,', '.join(exports.split())))
PY
${CLANG:-clang-19} -target arm64-apple-ios15 -fno-stack-protector -O2 -ffreestanding -c example/Pulse.m -o build/Pulse.o
${LD64:-ld64.lld-19} -arch arm64 -platform_version ios 15.0 15.0 -fixup_chains -Lbuild -Lexample -lSystem -lobjc -lFoundation -lUIKit -adhoc_codesign -o build/Pulse build/Pulse.o
python3 - <<'PY'
import plistlib,zipfile
with zipfile.ZipFile("build/assets/Pulse.ipa","w",zipfile.ZIP_DEFLATED) as z:
 z.write("build/Pulse","Payload/Pulse.app/Pulse")
 z.writestr("Payload/Pulse.app/Info.plist",plistlib.dumps(dict(CFBundleExecutable="Pulse",CFBundleIdentifier="dev.machpocket.pulse",CFBundlePackageType="APPL",CFBundleName="Pulse",CFBundleVersion="1",MinimumOSVersion="15.0")))
PY
