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

stub systemswift /usr/lib/swift/libswiftCore.dylib '_swift_once, __swift_stdlib_operatingSystemVersion, _swift_errorRetain, _swift_errorRelease'
stub js /System/Library/Frameworks/JavaScriptCore.framework/JavaScriptCore '_JSStringCreateWithUTF8CString, _JSStringGetUTF8CString, _JSStringGetLength, _JSStringGetCharactersPtr, _JSStringIsEqualToUTF8CString, _JSStringCreateWithCharacters, _JSStringIsEqual, _JSStringGetMaximumUTF8CStringSize, _JSStringRetain, _JSStringRelease'
compile -x c - -o wire.o <<'C'
typedef struct {long major,minor,patch;} Version;
extern Version _swift_stdlib_operatingSystemVersion(void);
extern void swift_once(long *,void (*)(void *),void *);
extern void *swift_errorRetain(void *);
extern void swift_errorRelease(void *);
extern void *JSStringCreateWithUTF8CString(const char *);
extern void *JSStringCreateWithCharacters(const unsigned short *,unsigned long);
extern const unsigned short *JSStringGetCharactersPtr(void *);
extern unsigned long JSStringGetUTF8CString(void *,char *,unsigned long);
extern unsigned long JSStringGetMaximumUTF8CStringSize(void *);
extern unsigned long JSStringGetLength(void *);
extern _Bool JSStringIsEqualToUTF8CString(void *,const char *);
extern _Bool JSStringIsEqual(void *,void *);
extern void *JSStringRetain(void *);
extern void JSStringRelease(void *);
static long token;
static void init(void *p){++*(int*)p;}
int main(void){
    int calls=0;
    swift_once(&token,init,&calls);
    swift_once(&token,init,&calls);
    if(calls!=1 || token!=-1) return 1;
    Version v=_swift_stdlib_operatingSystemVersion();
    if(v.major!=15 || v.minor || v.patch) return 2;
    if(swift_errorRetain(0)) return 3;
    swift_errorRelease(0);
    const char *text="Я🚀";
    void *s=JSStringCreateWithUTF8CString(text);
    if(!s || JSStringGetLength(s)!=3 || JSStringGetMaximumUTF8CStringSize(s)<7) return 4;
    void *t=JSStringCreateWithCharacters(JSStringGetCharactersPtr(s),3);
    if(!JSStringIsEqual(t,s) || JSStringRetain(s)!=s) return 5;
    JSStringRelease(s);
    char out[12];
    if(JSStringGetUTF8CString(s,out,6)!=3 || !JSStringIsEqualToUTF8CString(
        t,text) || out[2]) return 6;
    if(JSStringGetUTF8CString(s,out,sizeof out)!=7 || !JSStringIsEqualToUTF8CString(t,out)) return 7;
    JSStringRelease(s);
    JSStringRelease(t);
    return 60;
}
C
link -o Wire wire.o js.tbd systemswift.tbd -lSystem
python3 - <<'PY'
import zipfile
with zipfile.ZipFile("Wire.ipa","w") as z:
    z.write("Wire","Payload/Wire.app/Wire")
with zipfile.ZipFile("Oversized.ipa","w",zipfile.ZIP_DEFLATED) as z:
    z.write("Runtime","Payload/Runtime.app/Runtime")
    with z.open("Payload/Runtime.app/Frameworks/Mid.dylib","w") as stream:
        stream.write(open("Mid.dylib","rb").read())
        stream.write(bytes(8*1024*1024))
PY
