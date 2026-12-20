#!/bin/bash
set -euo pipefail
BT=${BT:-"$ANDROID_HOME/build-tools/37.0.0"}
API=${API:-"$ANDROID_HOME/platforms/android-37.0/android.jar"}
mkdir -p build/{gen,classes,lib/arm64-v8a,dex}
bash example/build.sh
SO=build/lib/arm64-v8a/libpocket.so
if [[ -n ${CROSS_GCC:-} ]]; then
  # GNU cross tools without an NDK. Generate a link-time-only import library
  # for the common LP64 libc ABI. Nothing from this stub goes in the APK.
  bash deps.sh $CROSS_GCC
  printf 'void dlopen(void) {}\nvoid dlsym(void) {}\n' | $CROSS_GCC -x c -ffreestanding -shared -nostdlib -Wl,-soname,libdl.so - -o build/dl-imports.so
  for name in pthread_once pthread_key_create pthread_getspecific pthread_setspecific madvise malloc realloc memmove localtime strchr strrchr strspn strcspn clock_gettime nanosleep getrandom iconv iconv_open iconv_close pthread_self pthread_create pthread_join sched_yield posix_memalign free memcpy memset memchr memcmp strncmp mmap munmap mprotect strlen strcmp snprintf; do
    echo "void $name(void) {}"
  done | $CROSS_GCC -x c -ffreestanding -shared -nostdlib -Wl,-soname,libc.so - -o build/imports.so
  $CROSS_GCC -ffreestanding -mno-outline-atomics -ffixed-x18 -O2 -Wall -Werror -fPIC -shared -nostdlib \
    -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" -Wl,-z,max-page-size=16384,-z,now,-z,relro,-z,defs,-soname,libpocket.so \
    runner.c build/deps/*.o -Wl,--gc-sections build/imports.so build/dl-imports.so -lgcc -o "$SO"
else
  compiler="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang"
  bash deps.sh "$compiler"
  "$compiler" \
    -O2 -fPIC -shared -Wall -Werror -Wl,-z,max-page-size=16384,-soname,libpocket.so runner.c build/deps/*.o -Wl,--gc-sections -ldl -o "$SO"
fi
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -I "$API" --manifest AndroidManifest.xml --java build/gen -A build/assets -o build/base.apk build/res.zip
CLASSES=$(mktemp -d build/classes/run-XXXXXX)
javac --release 11 -cp "$API" -d "$CLASSES" src/*.java build/gen/dev/machpocket/R.java
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --min-api 29 --lib "$API" --output build/dex "$CLASSES"/dev/machpocket/*.class
(cd build && zip -q base.apk lib/arm64-v8a/libpocket.so && zip -qj base.apk dex/classes.dex)
"$BT/zipalign" -f -P 16 4 build/base.apk build/aligned.apk
if [[ ! -f build/debug.jks ]]; then
  keytool -genkeypair -keystore build/debug.jks -alias pocket -storepass android -keypass android \
    -keyalg RSA -keysize 3072 -validity 3650 -dname "CN=MachPocket Development"
fi
java -jar "$BT/lib/apksigner.jar" sign --ks build/debug.jks --ks-pass pass:android --out build/MachPocket.apk build/aligned.apk
java -jar "$BT/lib/apksigner.jar" verify --verbose build/MachPocket.apk
