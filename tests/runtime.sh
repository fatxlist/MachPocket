#!/bin/bash
# SPDX-License-Identifier: MIT
set -eu
mkdir -p build/runtime
cd build/runtime
compile() {
    "${CLANG:-clang-19}" -target arm64-apple-ios15 -fno-stack-protector -ffreestanding -O1 -c "$@"
}
link() {
    "${LD64:-ld64.lld-19}" -arch arm64 -platform_version ios 15.0 15.0 -fixup_chains -L../../example "$@"
}
stub() {
    cat >"$1.tbd" <<TBD
--- !tapi-tbd
tbd-version: 4
targets: [ arm64-ios ]
install-name: '$2'
exports:
  - targets: [ arm64-ios ]
    symbols: [ $3 ]
...
TBD
}
stub cpp /usr/lib/libc++.1.dylib '__Znwm, __ZdlPv, __ZdlPvm'
stub swift /usr/lib/swift/libswiftCore.dylib '_swift_slowAlloc, _swift_slowDealloc'
stub optional /System/Library/Frameworks/WidgetKit.framework/WidgetKit _optional
compile -x c - -o leaf.o <<'C'
int leaf(int a){return a+4;}
C
link -dylib -install_name @rpath/Leaf.dylib -o Leaf.dylib leaf.o
compile -x c - -o mid.o <<'C'
extern int leaf(int);
int mid(int a){return leaf(a)*2;}
C
link -dylib -install_name @rpath/Mid.dylib -o Mid.dylib mid.o Leaf.dylib
compile -x c++ -fno-exceptions -fno-rtti - -o main.o <<'CPP'
extern "C" int mid(int);
extern "C" void *swift_slowAlloc(unsigned long,unsigned long);
extern "C" void swift_slowDealloc(void *,unsigned long,unsigned long);
extern "C" int optional(void) __attribute__((weak_import));
extern "C" int main(){
    if(optional) return optional();
    int *p=(int*)swift_slowAlloc(64,63);
    if(!p || ((unsigned long)p&63)) return 1;
    volatile int *q=new int(17);
    *p=mid(*q);
    delete q;
    int result=*p;
    swift_slowDealloc(p,64,63);
    return result;
}
CPP
link -o Runtime main.o Mid.dylib cpp.tbd swift.tbd -weak_library optional.tbd -lSystem
python3 - <<'PY'
import zipfile
with zipfile.ZipFile("Runtime.ipa","w") as z:
    z.write("Runtime","Payload/Runtime.app/Runtime")
    for lib in ("Leaf.dylib","Mid.dylib"):
        z.write(lib,"Payload/Runtime.app/Frameworks/"+lib)
PY
