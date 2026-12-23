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

# A real 40 MiB file-backed __TEXT section, read at both ends by the guest.
"${CLANG:-clang-19}" -target arm64-apple-ios15 -c -x assembler - -o payload.o <<'ASM'
.section __TEXT,__payload
.globl _payload
.private_extern _payload
_payload:
.byte 30
.space 41943038
.byte 40
ASM
compile -x c - -o large.o <<'C'
extern const volatile unsigned char payload[];
int large(void){return payload[0]+payload[40*1024*1024-1];}
C
stub cf /System/Library/Frameworks/CoreFoundation.framework/CoreFoundation '_CFStringCreateWithCString, _CFStringGetLength, _CFStringGetCString, _CFRelease'
stub cg /System/Library/Frameworks/CoreGraphics.framework/CoreGraphics '_CGColorSpaceCreateDeviceRGB, _CGColorSpaceRelease, _CGBitmapContextCreate, _CGBitmapContextGetData, _CGContextSetRGBFillColor, _CGContextFillRect, _CGContextClearRect, _CGContextRelease'
compile ../../tests/Atlas.c -o atlas.o
link -dylib -install_name @rpath/Large.dylib -o Large.dylib large.o payload.o
link -o Atlas atlas.o Large.dylib cf.tbd cg.tbd -lSystem
python3 - <<'PY'
import zipfile, struct
from pathlib import Path
with zipfile.ZipFile("Atlas.ipa","w",zipfile.ZIP_DEFLATED) as z:
    z.write("Atlas","Payload/Atlas.app/Atlas")
    z.write("Large.dylib","Payload/Atlas.app/Frameworks/Large.dylib")
# Header-only fixture: 97 mandatory dependencies and one optional dependency.
head=bytearray(Path("Mid.dylib").read_bytes()[:32])
commands=bytearray(struct.pack("<6I",0x32,24,2,0,0,0))
for i in range(98):
    path=f"/usr/lib/Missing{i:02}.dylib".encode()+b"\0"
    size=(24+len(path)+7)&~7
    commands+=struct.pack("<6I",12 if i<97 else 0x80000018,size,24,0,0,0)+path.ljust(size-24,b"\0")
struct.pack_into("<II",head,16,99,len(commands))
with zipfile.ZipFile("Missing.ipa","w",zipfile.ZIP_DEFLATED) as z:
    z.write("Atlas","Payload/Atlas.app/Atlas")
    z.writestr("Payload/Atlas.app/Frameworks/Large.dylib",head+commands)
PY

# A tiny program plus a 160 MiB zero-filled section in a separate library.
stub sql /usr/lib/libsqlite3.dylib '_sqlite3_open, _sqlite3_close, _sqlite3_prepare_v2, _sqlite3_column_int, _sqlite3_step, _sqlite3_finalize'
stub xml /usr/lib/libxml2.2.dylib '_xmlStrdup, _xmlFree, _xmlStrlen, _xmlStrEqual'
stub iconv /usr/lib/libiconv.2.dylib '_iconv_open, _iconv, _iconv_close'
stub z /usr/lib/libz.1.dylib '_compress, _uncompress'
stub media /System/Library/Frameworks/QuartzCore.framework/QuartzCore _CACurrentMediaTime
stub font /System/Library/Frameworks/CoreText.framework/CoreText '_CTFontCreateWithName, _CTFontGetSize, _CTFontCopyPostScriptName'
stub png /System/Library/Frameworks/ImageIO.framework/ImageIO '_CGImageSourceCreateWithData, _CGImageSourceGetType, _CGImageSourceGetCount'
stub cfdata /System/Library/Frameworks/CoreFoundation.framework/CoreFoundation '_CFDataCreate, _CFStringCreateWithCString, _CFStringGetCString'
stub dispatch /usr/lib/libSystem.B.dylib '_dispatch_apply_f, _puts, _strcmp'
python3 - <<'PY'
import zlib,struct
def chunk(name,data):
    return struct.pack(">I",len(data))+name+data+struct.pack(">I",zlib.crc32(name+data))
pixel=b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",1,1,8,6,0,0,0))+chunk(b"IDAT",zlib.compress(bytes([0,44,55,66,255])))+chunk(b"IEND",b"")
open("pixel.h","w").write("static const unsigned char pixel[]={"+",".join(map(str,pixel))+"};")
PY
compile -x c - -o sparse.o <<'C'
static volatile unsigned char arena[160*1024*1024];
int sparse(void){
    if(arena[0] || arena[sizeof arena-1]) return -1;
    arena[sizeof arena-1]=80;
    return arena[sizeof arena-1];
}
C
link -dylib -install_name @rpath/Sparse.dylib -o Sparse.dylib sparse.o
compile -I. ../../tests/Relay.c -o relay.o
link -o Relay relay.o Sparse.dylib sql.tbd z.tbd iconv.tbd xml.tbd media.tbd font.tbd png.tbd cfdata.tbd systemswift.tbd dispatch.tbd
python3 - <<'PY'
import zipfile
with zipfile.ZipFile("Relay.ipa","w",zipfile.ZIP_DEFLATED) as z:
    z.write("Relay","Payload/Relay.app/Relay")
    z.write("Sparse.dylib","Payload/Relay.app/Frameworks/Sparse.dylib")
PY
# Position chained imports far beyond the header without adding a heap-sized fixture.
python3 - <<'PY'
import struct, zipfile
from pathlib import Path
lib=bytearray(Path("Mid.dylib").read_bytes())
pos=32
for _ in range(struct.unpack_from("<I",lib,16)[0]):
    cmd,size=struct.unpack_from("<II",lib,pos)
    if cmd==0x80000034:
        off,n=struct.unpack_from("<II",lib,pos+8)
        fix=lib[off:off+n]
        far=40*1024*1024
        struct.pack_into("<I",lib,pos+8,far)
        break
    pos+=size
else:
    raise RuntimeError("no fixup header")
with zipfile.ZipFile("Distant.ipa","w",zipfile.ZIP_DEFLATED) as z:
    z.write("Runtime","Payload/Runtime.app/Runtime")
    with z.open("Payload/Runtime.app/Frameworks/Mid.dylib","w") as stream:
        stream.write(lib)
        remain=far-len(lib)
        while remain>0:
            chunk=min(65536,remain)
            stream.write(bytes(chunk))
            remain-=chunk
        stream.write(fix)
PY

stub cm /System/Library/Frameworks/CoreMedia.framework/CoreMedia '_CMTimeMake, _CMTimeMakeWithEpoch, _CMTimeGetSeconds, _CMTimeCompare, _kCMTimeZero, _CMBlockBufferCreateWithMemoryBlock, _CMBlockBufferGetDataLength, _CMBlockBufferReplaceDataBytes, _CMBlockBufferGetDataPointer, _CMBlockBufferCopyDataBytes'
stub cftime /System/Library/Frameworks/CoreFoundation.framework/CoreFoundation _CFAbsoluteTimeGetCurrent
stub task /usr/lib/swift/libswift_Concurrency.dylib '_swift_task_alloc, _swift_task_dealloc, _swift_task_dealloc_through, _swift_task_getCurrent'
stub sf /usr/lib/swift/libswiftFoundation.dylib '_$s10Foundation4DateV30timeIntervalSinceReferenceDateSdvgZ, _$s10Foundation4DateV39timeIntervalBetween1970AndReferenceDateSdvgZ'
stub gles /System/Library/Frameworks/OpenGLES.framework/OpenGLES '_glViewport, _glClearColor, _glClear, _glEnable, _glScissor, _glReadPixels, _glGetError'
compile ../../tests/Prism.c -o prism.o
compile -DGPU ../../tests/Prism.c -o gpu.o
link -o Prism prism.o cm.tbd task.tbd sf.tbd cftime.tbd -lSystem
link -o PrismGL gpu.o gles.tbd -lSystem
python3 - <<'PY'
import zipfile
for name in ('Prism','PrismGL'):
    with zipfile.ZipFile(name+'.ipa','w',zipfile.ZIP_DEFLATED) as z:
        z.write(name,f'Payload/{name}.app/{name}')
PY

stub aurora /System/Library/Frameworks/OpenGLES.framework/OpenGLES '_glCreateShader, _glShaderSource, _glCompileShader, _glCreateProgram, _glAttachShader, _glLinkProgram, _glUseProgram, _glGenTextures, _glBindTexture, _glTexImage2D, _glTexParameteri, _glGetUniformLocation, _glUniform1f, _glUniform1i, _glViewport, _glClearColor, _glClear, _glDrawArrays, _glFlush, _glGetError'
compile ../../tests/Aurora.c -o aurora.o
link -o Aurora aurora.o aurora.tbd -lSystem
python3 - <<'PY'
import zipfile
with zipfile.ZipFile("Aurora.ipa","w",zipfile.ZIP_DEFLATED) as z:
    z.write("Aurora","Payload/Aurora.app/Aurora")
PY

stub tide /System/Library/Frameworks/OpenGLES.framework/OpenGLES '_glCreateShader, _glShaderSource, _glCompileShader, _glCreateProgram, _glAttachShader, _glLinkProgram, _glUseProgram, _glGenBuffers, _glBindBuffer, _glBufferData, _glVertexAttribPointer, _glEnableVertexAttribArray, _glDrawElements, _glGetUniformLocation, _glUniform1f, _glViewport, _glFlush, _glGetError'
stub touch /System/Library/Frameworks/UIKit.framework/UIKit _MPPollTouch
stub tick /System/Library/Frameworks/QuartzCore.framework/QuartzCore _CACurrentMediaTime
compile ../../tests/Tide.c -o tide.o
link -o Tide tide.o tide.tbd touch.tbd tick.tbd -lSystem
python3 - <<'PY'
import zipfile
with zipfile.ZipFile("Tide.ipa","w",zipfile.ZIP_DEFLATED) as z:
    z.write("Tide","Payload/Tide.app/Tide")
PY

stub drift /System/Library/Frameworks/OpenGLES.framework/OpenGLES '_glCreateShader, _glShaderSource, _glCompileShader, _glCreateProgram, _glAttachShader, _glLinkProgram, _glUseProgram, _glGenTextures, _glActiveTexture, _glBindTexture, _glTexParameteri, _glGetUniformLocation, _glUniform1f, _glUniform1i, _glViewport, _glDrawArrays, _glFlush, _glGetError'
stub gestures /System/Library/Frameworks/UIKit.framework/UIKit '_MPPollTouches, _MPTextureNamed'
compile ../../tests/Drift.c -o drift.o
link -o Drift drift.o drift.tbd gestures.tbd tick.tbd -lSystem
java -Djava.awt.headless=true ../../tests/DriftArt.java
python3 - <<'PY'
import zipfile
with zipfile.ZipFile("Drift.ipa","w",zipfile.ZIP_DEFLATED) as z:
    for name in ("Drift","Balloon.png","Dusk.jpg"):
        z.write(name,"Payload/Drift.app/"+name)
PY

compile -fobjc-arc ../../tests/Keep.m -o keep.o
link -L.. -lSystem -lobjc -lFoundation -lUIKit -adhoc_codesign -o Keep keep.o
python3 - <<'PY'
import plistlib,zipfile
with zipfile.ZipFile("Keep.ipa","w",zipfile.ZIP_DEFLATED) as z:
    z.write("Keep","Payload/Keep.app/Keep")
    z.writestr("Payload/Keep.app/Info.plist",plistlib.dumps(dict(CFBundleExecutable="Keep",
        CFBundleIdentifier="dev.machpocket.keep",CFBundleDisplayName="Keep",CFBundleShortVersionString="1.0")))
PY
compile -fobjc-arc ../../tests/Memo.m -o memo.o
link -L.. -lSystem -lobjc -lFoundation -lUIKit -adhoc_codesign -o Memo memo.o
python3 - <<'PY'
import plistlib,zipfile
with zipfile.ZipFile("Memo.ipa","w",zipfile.ZIP_DEFLATED) as z:
    z.write("Memo","Payload/Memo.app/Memo")
    z.writestr("Payload/Memo.app/Info.plist",plistlib.dumps(dict(CFBundleExecutable="Memo",
        CFBundleIdentifier="dev.machpocket.memo",CFBundleDisplayName="Memo",CFBundleShortVersionString="1.0")))
PY
