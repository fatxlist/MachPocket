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
    ('objc','/usr/lib/libobjc.A.dylib','_class_getName _object_getClass _sel_getName _sel_registerName _sel_isEqual _objc_unsafeClaimAutoreleasedReturnValue _objc_retain _objc_release _objc_retainAutoreleasedReturnValue _objc_autoreleaseReturnValue _objc_storeStrong _objc_autoreleasePoolPush _objc_autoreleasePoolPop _objc_msgSendSuper2 _objc_alloc _objc_alloc_init __objc_empty_cache _objc_msgSend _objc_allocateClassPair _objc_registerClassPair _class_addMethod'),
    ('Foundation','/System/Library/Frameworks/Foundation.framework/Foundation','_NSClassFromString _OBJC_CLASS_$_NSUserDefaults _OBJC_CLASS_$_NSFileManager _NSStringFromClass _OBJC_CLASS_$_NSNumber _OBJC_METACLASS_$_NSObject ___CFConstantStringClassReference _NSLog _OBJC_CLASS_$_NSObject _OBJC_CLASS_$_NSString _OBJC_CLASS_$_NSArray _OBJC_CLASS_$_NSDictionary'),
    ('UIKit','/System/Library/Frameworks/UIKit.framework/UIKit','_OBJC_METACLASS_$_UIViewController _OBJC_METACLASS_$_UIResponder _OBJC_CLASS_$_UIResponder _OBJC_CLASS_$_UITextField _UIApplicationMain _OBJC_CLASS_$_UIViewController _OBJC_CLASS_$_UIWindow _OBJC_CLASS_$_UILabel _OBJC_CLASS_$_UIImage _OBJC_CLASS_$_UIImageView _OBJC_CLASS_$_UIButton')]:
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

${CLANG:-clang-19} -target arm64-apple-ios15 -Iexample/hello -fno-stack-protector -O2 -c example/hello/Hello.m -o build/Hello.o
${LD64:-ld64.lld-19} -arch arm64 -platform_version ios 15.0 15.0 -fixup_chains -Lbuild -Lexample -lSystem -lFoundation -adhoc_codesign -o build/assets/Hello build/Hello.o
cp example/hello/LICENSE build/assets/HELLO-LICENSE.txt

# A small pure-function dylib loaded from Payload/Linked.app/Frameworks.
for src in Linked Scale; do
  ${CLANG:-clang-19} -target arm64-apple-ios15 -fno-stack-protector -O2 -ffreestanding -c example/$src.c -o build/$src.o
done
${LD64:-ld64.lld-19} -arch arm64 -platform_version ios 15.0 15.0 -dylib -install_name @rpath/Scale.dylib -o build/Scale.dylib build/Scale.o
${LD64:-ld64.lld-19} -arch arm64 -platform_version ios 15.0 15.0 -fixup_chains -Lexample -lSystem -o build/Linked build/Linked.o build/Scale.dylib
python3 - <<'PY'
import plistlib,zipfile
with zipfile.ZipFile("build/assets/Linked.ipa","w",zipfile.ZIP_DEFLATED) as z:
 z.write("build/Linked","Payload/Linked.app/Compute")
 z.write("build/Scale.dylib","Payload/Linked.app/Frameworks/Scale.dylib")
 z.writestr("Payload/Linked.app/Info.plist",plistlib.dumps(dict(CFBundleExecutable="Compute",CFBundleIdentifier="dev.machpocket.linked",CFBundleDisplayName="Linked",CFBundleShortVersionString="1.0"),fmt=plistlib.FMT_BINARY))
PY

# Two independent dependencies, loaded using the original Mach-O library ordinal.
for src in Up Down; do
  ${CLANG:-clang-19} -target arm64-apple-ios15 -O2 -ffreestanding -c example/$src.c -o build/$src.o
  path=Up.dylib
  if [ "$src" = Down ]; then path=Down.framework/Down; fi
  ${LD64:-ld64.lld-19} -arch arm64 -platform_version ios 15.0 15.0 -dylib -install_name @rpath/$path -o build/$src.dylib build/$src.o
done
${CLANG:-clang-19} -target arm64-apple-ios15 -fobjc-arc -fno-stack-protector -O2 -c example/Score.m -o build/Score.o
${LD64:-ld64.lld-19} -arch arm64 -platform_version ios 15.0 15.0 -fixup_chains -Lbuild -Lexample -lSystem -lobjc -lFoundation -lUIKit -adhoc_codesign -o build/Score build/Score.o build/Up.dylib build/Down.dylib
python3 - <<'PY'
import plistlib,zipfile
with zipfile.ZipFile("build/assets/Score.ipa","w",zipfile.ZIP_DEFLATED) as z:
 z.write("build/Score","Payload/Score.app/Score")
 z.write("build/Down.dylib","Payload/Score.app/Frameworks/Down.framework/Down")
 z.write("build/Up.dylib","Payload/Score.app/Frameworks/Up.dylib")
 z.writestr("Payload/Score.app/Info.plist",plistlib.dumps(dict(CFBundleExecutable="Score",CFBundleIdentifier="dev.machpocket.score",CFBundleDisplayName="Score",CFBundleShortVersionString="1.0")))
PY
python3 tests/many.py "${CLANG:-clang-19}" "${LD64:-ld64.lld-19}"
bash tests/runtime.sh
