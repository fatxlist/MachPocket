// SPDX-License-Identifier: MIT
// Mach-O LC_SEGMENT_64, LC_MAIN and dyld chained fixup layouts.
// Only for trusted, unencrypted, self-contained arm64 programs.
#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>
#include <stdio.h>
typedef unsigned char byte;
typedef uint32_t u32;
typedef uint64_t u64;
static u32 word(const byte *p) { u32 v; memcpy(&v,p,4); return v; }
static u64 wide(const byte *p) { u64 v; memcpy(&v,p,8); return v; }
static unsigned half(const byte *p) { return p[0]+256u*p[1]; }
static char output[16384];
static size_t used;
static int line(const char *s) {
    while (*s && used<sizeof output-2) output[used++]=*s++;
    if (used<sizeof output-1) output[used++]='\n';
    output[used]=0;
    return 0;
}
#include "bridge.h"
struct segment { u64 addr, size, offset, bytes; unsigned prot; };
#define BASE 0x100000000ULL
#define LIMIT (64u<<20)
static int fits(u64 off,u64 len,u64 n) { return off<=n && len<=n-off; }

#include "runtime.h"
#include "dylib.h"
#include "metadata.h"

// Import format DYLD_CHAINED_IMPORT and pointers DYLD_CHAINED_PTR_64 / 64_OFFSET.
static int link_image(byte *mem, const byte *f, size_t n, struct segment *seg, unsigned count, const Imports *imports, u64 base, u64 extent) {
    if(n<28 || word(f) || word(f+20)!=1 || word(f+24)) return 0;
    u64 st=word(f+4), im=word(f+8), names=word(f+12), total=word(f+16);
    if(!fits(st,4+4*count,n) || word(f+st)!=count || !fits(im,total*4,n) || names>n) return 0;
    for(unsigned i=0;i<count;i++){
        u64 rel=word(f+st+4+i*4);
        if(!rel) continue;
        u64 pos=st+rel;
        if(!fits(pos,22,n) || !(seg[i].prot&2)) return 0;
        const byte *s=f+pos;
        unsigned page=half(s+4), fmt=half(s+6), pages=half(s+20);
        if((fmt!=2 && fmt!=6) || (page!=4096 && page!=16384) ||
           !fits(pos,22+pages*2,n) || wide(s+8)!=seg[i].addr-base) return 0;
        for(unsigned j=0;j<pages;j++){
            unsigned off=half(s+22+2*j);
            if(off==65535) continue;
            for(;;){
                u64 slot=(u64)j*page+off;
                if((off&3) || off>page-8 || !fits(slot,8,seg[i].bytes)) return 0;
                byte *p=mem+(seg[i].addr-base)+slot;
                u64 raw=wide(p), value;
                if(raw>>63){
                    u64 id=raw&0xffffff;
                    if(id>=total || ((raw>>24)&255)) return 0;
                    u32 imp=word(f+im+id*4);
                    u64 name=names+(imp>>9);
                    if(!(imp&255) || (imp&255)>imports->count || name>=n || !memchr(f+name,0,n-name)) return 0;
                    const char *sym=(const char*)f+name;
                    const char *path=imports->path[imp&255];
                    Library *lib=library_lookup(path);
                    value=lib?library_symbol(lib,sym):runtime_symbol(path,sym);
                    if(!value && !(imp&256)){
                        snprintf(output,sizeof output,"Unsupported symbol %.180s (%.180s)",sym,path);
                        return 0;
                    }
                } else {
                    u64 target=(raw&0xfffffffffULL)-(fmt==2?base:0);
                    if(target>=extent || ((raw>>36)&255)) return 0;
                    value=(uintptr_t)(mem+target);
                }
                memcpy(p,&value,8);
                unsigned step=(raw>>51)&4095;
                if(!step) break;
                off+=step*4;
            }
        }
    }
    return 1;
}

static const char *run(const byte *b,size_t n,char *arg) {
    used=0; output[0]=0;
    if(!unpack(&b,&n)) return output[0]?output:"Unsupported dylib or Framework structure.";
    u64 class_offset=0,class_bytes=0;
    if(n<32 || word(b)!=0xfeedfacf || word(b+4)!=0x100000c || (word(b+8)&0xffffff)>1 ||
       word(b+12)!=2 || !(word(b+24)&0x200000)) return "A thin ARM64 Mach-O PIE for iOS is required.";
    u32 commands=word(b+16);
    u64 end=32ULL+word(b+20), pos=32, entry=0, fix=0, len=0, high=BASE;
    int ios=0, encrypted=0, unsupported=0;
    Imports imports={0};
    struct segment seg[32];
    unsigned count=0;
    const char *bad="Corrupted or unsupported Mach-O structure.";
    if(end>n || commands>1024) return bad;
    for(unsigned i=0;i<commands;i++){
        if(!fits(pos,8,end)) return bad;
        const byte *p=b+pos;
        u32 cmd=word(p), size=word(p+4);
        if(size<8 || (size&7) || !fits(pos,size,end)) return bad;
        pos+=size;
        switch(cmd){
        case 0x19: {
            if(size<72 || count>=32 || word(p+64)>(size-72)/80) return bad;
            struct segment s={wide(p+24),wide(p+32),wide(p+40),wide(p+48),word(p+60)};
            seg[count++]=s;
            if(!s.addr && !s.prot && !s.bytes) continue;
            if(s.addr<high || (s.addr&16383) || !s.size || !fits(s.addr,s.size,BASE+LIMIT) ||
               !fits(s.offset,s.bytes,n) || s.bytes>s.size || (s.prot!=1 && s.prot!=3 && s.prot!=5)) return bad;
            if(s.prot==5 && (s.addr!=BASE || s.offset || s.bytes<end)) return bad;
            high=s.addr+s.size;
            for(unsigned k=0;k<word(p+64);k++){
                const byte *section=p+72+80*k;
                if(!memcmp(section,"__objc_classlist",16)){
                    u64 addr=wide(section+32);
                    class_bytes=wide(section+40);
                    if(addr<s.addr || !fits(addr-s.addr,class_bytes,s.bytes) ||
                       class_bytes>128 || class_bytes%8 || class_offset) return bad;
                    class_offset=addr-BASE;
                }
                u32 type=word(section+64)&255;
                if(type==9 || type==10 || (type>=17 && type<=21) || type==22) unsupported=1;
            }
            break;
        }
        case 0x80000028: if(size<24 || entry) return bad; entry=wide(p+8); break;
        case 0x32: if(size<24) return bad; ios=word(p+8)==2; break;
        case 0x25: ios=1; break;
        case 0x2c: if(size<24) return bad; encrypted|=word(p+16)!=0; break;
        case 0x80000034:
            if(size<16 || fix) return bad;
            fix=word(p+8); len=word(p+12);
            if(!fix || !fits(fix,len,n)) return bad;
            break;
        case 12: case 0x80000018: {
            if(size<24) return bad;
            u32 name=word(p+8);
            if(name>=size || !memchr(p+name,0,size-name)) return bad;
            const char *path=(const char*)p+name;
            if(imports.count>=MAX_ORDINAL) return bad;
            imports.path[++imports.count]=path;
            if(cmd==12 && !library_lookup(path) && !system_path(path)) unsupported=1;
            break;
        }
        case 0x80000022:
            if(size<48 || word(p+12)||word(p+20)||word(p+28)||word(p+36)) unsupported=1;
            break;
        case 2: case 11: case 14: case 27: case 29: case 38: case 41:
        case 0x80000033: case 0x8000001c: case 0x2a: break;
        default: unsupported=1;
        }
    }
    if(encrypted) return "Encrypted binary. Provide your own unencrypted build.";
    if(unsupported) return "Requires iOS system libraries or features. Only a subset of UIKit, Foundation, and Swift functions is available.";
    if(!ios || pos!=end || entry<end || (entry&3)) return bad;
    int valid=0;
    for(unsigned i=0;i<count;i++)
        if(seg[i].prot==5 && fits(entry,4,seg[i].bytes)) valid=1;
    if(!valid) return bad;
    byte *mem=mmap(NULL,LIMIT,PROT_NONE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0);
    if(mem==MAP_FAILED) return "Out of memory.";
    const char *result="Android denied memory mapping.";
    for(unsigned i=0;i<count;i++){
        struct segment s=seg[i];
        if(!s.prot) continue;
        byte *dst=mem+(s.addr-BASE);
        if(mprotect(dst,s.size,PROT_READ|PROT_WRITE)) goto done;
        copy_segment(dst,b+s.offset,s.bytes);
    }
    if(fix && !link_image(mem,b+fix,len,seg,count,&imports,BASE,LIMIT)){
        result=output[0]?output:"Unsupported import or dyld binding format.";
        goto done;
    }
    for(unsigned i=0;i<count;i++){
        struct segment s=seg[i];
        if(!s.prot) continue;
        byte *dst=mem+(s.addr-BASE);
        if(s.prot&4) __builtin___clear_cache((char*)dst,(char*)dst+s.bytes);
        if(mprotect(dst,s.size,s.prot)) goto done;
    }
    if(class_bytes && !install_classes(mem,seg,count,class_offset,class_bytes)){
        result="Unsupported Objective-C class structure or method signature.";
        goto done;
    }
    char name[]="MachPocket", *argv[]={name,*arg?arg:NULL,NULL}, *empty[]={NULL};
    typedef int (*Start)(int,char**,char**,char**);
    if(!gl_enter()){
        snprintf(output,sizeof output,"Could not create an offscreen EGL ES 3 context. EGL error 0x%04x, eglInitialize: %lld ms",
                 (unsigned)gpu.GetError(),init_ms);
        result=output;
        goto done;
    }
    if(soft_used && pixel_call){
        if(frame_mode && pixel_only){result="Pixel readback and window drawing cannot be mixed.";goto done;}
        gl_stage(12);
        egl_timer(1);
        long long start=gl_millis();
        int ready=pixel_call(frame_mode?3:0,0,0,0,0,0,NULL);
        egl_timer(0);
        if(!ready){result="Could not start Android EGL relay.";goto done;}
        char info[112];
        snprintf(info,sizeof info,"Graphics: Android EGL relay, startup: %lld ms",gl_millis()-start);
        line(info);
    } else if(soft_used) line("Graphics: CPU RGBA8");
    if(gpu.needed){
        char info[112];
        snprintf(info,sizeof info,"Graphics: EGL ES 3, eglInitialize: %lld ms",init_ms);
        line(info);
    }
    gl_stage(10);
    int status=((Start)(mem+entry))(*arg?2:1,argv,empty,empty);
    gl_leave();
    if(bridge_error){result=bridge_reason();goto done;}
    if(window && !status) return snapshot(); // Retain code for target/action until worker exits.

    if(used<sizeof output-64) snprintf(output+used,sizeof output-used,"\nmain → %d",status);
    result=output;
done:
    munmap(mem,LIMIT);
    return result;
}
// An event carries the current single-line fields as (row, UTF-8 length, bytes).
static const char *guest_tap(unsigned index,const byte *fields,size_t length){
    unsigned seen=0;
    while(length){
        if(length<2 || !window || !content()) return "Invalid field packet.";
        unsigned row=fields[0], n=fields[1];
        fields+=2;length-=2;
        if(row>=16 || row>=content()->count || (seen&(1u<<row)) || n>length || memchr(fields,0,n))
            return "Invalid field data.";
        seen|=1u<<row;
        Object *field=content()->items[row];
        if(!owned(field) || field->kind!=FIELD) return "Missing text field.";
        if(!field->value || strlen(text_of(field->value))!=n ||
           memcmp(text_of(field->value),fields,n)){
            Object *value=make(STRING);
            if(!value) return bridge_reason();
            memcpy(value->text,fields,n);
            field->value=value;
        }
        fields+=n;length-=n;
    }
    if(!gl_enter()) return "Could not rebind EGL context.";
    gl_stage(10);
    const char *result;
    if(index>=250 && index<=252){
        lifecycle(index);
        result=bridge_error?bridge_reason():index==252?"Window closed.":snapshot();
    } else result=tap(index);
    gl_leave();
    return result;
}
#ifdef HOST_TEST
#include <stdlib.h>
int main(int argc,char **argv){
    static byte data[80*1024*1024+12+4*MAX_LIBRARIES];
    size_t n=fread(data,1,sizeof data,stdin);
    cpu_gl=1;
    const char *path=getenv("KEEP_STATE");
    if(path){
        FILE *f=fopen(path,"rb");
        if(f){
            if(!fread(records,sizeof records,1,f) || !valid_store()) return 2;
            fclose(f);
        }
    }
    puts(run(data,n,argc>1?argv[1]:""));
    for(int i=2;i<argc;i++){
        byte packet[257];
        size_t n=strlen(argv[i]+1);
        if(n>255) return 4;
        packet[0]=1;packet[1]=n;
        memcpy(packet+2,argv[i]+1,n);
        puts(guest_tap(argv[i][0]=='p'?250:argv[i][0]=='r'?251:argv[i][0]=='q'?252:argv[i][0]-'0',packet,n?n+2:0));
    }
    if(path && dirty){
        FILE *f=fopen(path,"wb");
        if(!f || !fwrite(records,sizeof records,1,f) || fclose(f)) return 3;
    }
    return 0;
}
#else
#include <jni.h>
JNIEXPORT jboolean JNICALL Java_dev_machpocket_Worker_restore(JNIEnv *e,jclass cls,jbyteArray state){
    (void)cls;
    if(!state) return JNI_TRUE;
    if((*e)->GetArrayLength(e,state)!=sizeof records) return JNI_FALSE;
    (*e)->GetByteArrayRegion(e,state,0,sizeof records,(jbyte*)records);
    return valid_store();
}
JNIEXPORT jbyteArray JNICALL Java_dev_machpocket_Worker_changes(JNIEnv *e,jclass cls){
    (void)cls;
    if(!dirty || bridge_error) return NULL;
    jbyteArray out=(*e)->NewByteArray(e,sizeof records);
    if(out){
        (*e)->SetByteArrayRegion(e,out,0,sizeof records,(const jbyte*)records);
        dirty=0;
    }
    return out;
}
// Query the same symbol registry as the loader, without opening an EGL context
// or executing guest code. The UI process and the isolated worker are separate.
JNIEXPORT jint JNICALL Java_dev_machpocket_Compatibility_probe(JNIEnv *e,jclass cls,jstring library,jstring symbol){
    (void)cls;
    const char *path=(*e)->GetStringUTFChars(e,library,NULL);
    if(!path) return -1;
    const char *sym=(*e)->GetStringUTFChars(e,symbol,NULL);
    jint result=-1;
    if(sym){
        if(!strcmp(path,GL_PATH)) result=gl_known(sym)?2:0;
        else if(system_path(path)) result=runtime_symbol(path,sym)?1:0;
        (*e)->ReleaseStringUTFChars(e,symbol,sym);
    }
    (*e)->ReleaseStringUTFChars(e,library,path);
    return result;
}
static int relay_mode;
JNIEXPORT void JNICALL Java_dev_machpocket_Worker_configure(JNIEnv *e,jclass cls,jint mode,jobject stage){
    (void)cls;
    cpu_gl=mode==1;
    relay_mode=mode==2;
    if(stage && (*e)->GetDirectBufferCapacity(e,stage)>=2)
        progress_byte=(*e)->GetDirectBufferAddress(e,stage);
    if(relay_mode && progress_byte && (*e)->GetDirectBufferCapacity(e,stage)>=16+98304)
        commands=(uint32_t*)(progress_byte+16);
    gl_stage(1);
}
// Worker serializes transactions. These local JNI references are valid only
// on the calling thread during run(), never during a subsequent tap.
static JNIEnv *worker_env;
static jobject worker_instance;
static jmethodID timer_method,pixels_method,commands_method;
static pthread_t owner_thread;
static int relay_pixels(int op,int x,int y,int w,int h,uint32_t color,void *dst){
    if(!pthread_equal(owner_thread,pthread_self())) return 0;
    JNIEnv *e=worker_env;
    jbyteArray reply=(*e)->CallObjectMethod(e,worker_instance,pixels_method,op,x,y,w,h,(jint)color);
    if(!reply) return 0;
    int len=op==2?w*h*4:0;
    int ok=(*e)->GetArrayLength(e,reply)==len;
    if(ok && len) (*e)->GetByteArrayRegion(e,reply,0,len,dst);
    (*e)->DeleteLocalRef(e,reply);
    return ok;
}
static int send_commands(const void *src,int size,int present){
    if(!pthread_equal(owner_thread,pthread_self())) return 0;
    JNIEnv *e=worker_env;
    if(src!=commands || commands==local_commands || size<0 || size>98304) return 0;
    jlong state=(*e)->CallLongMethod(e,worker_instance,commands_method,(jint)size,(jboolean)present);
    if(present && state) touch_state=(uint64_t)state;
    int ok=state!=0;
    return ok;
}
static void set_egl_timer(int active){
    (*worker_env)->CallVoidMethod(worker_env,worker_instance,timer_method,(jboolean)active);
}
JNIEXPORT jbyteArray JNICALL Java_dev_machpocket_Worker_execute(JNIEnv *e,jobject worker,jobject data,jbyteArray arg,jboolean fileBacked){
    mapped_input=data && fileBacked;
    const byte *b=data?(*e)->GetDirectBufferAddress(e,data):NULL;
    jlong bytes=data?(*e)->GetDirectBufferCapacity(e,data):0;
    if(data && (!b || bytes<0)) return NULL;
    char a[4114]={0};
    int size=(*e)->GetArrayLength(e,arg);
    if(size<0 || size>(data?256:4113) || (!data && !size)) return NULL;
    (*e)->GetByteArrayRegion(e,arg,0,size,(jbyte*)a);
    if((data && !cpu_gl) || relay_mode){
        jclass cls=(*e)->GetObjectClass(e,worker);
        if(!cls) return NULL;
        timer_method=(*e)->GetMethodID(e,cls,"initializingEgl","(Z)V");
        if(!timer_method) return NULL;
        if(relay_mode){
            pixels_method=(*e)->GetMethodID(e,cls,"pixels","(IIIIII)[B");
            if(!pixels_method) return NULL;
            commands_method=(*e)->GetMethodID(e,cls,"commands","(IZ)J");
            if(!commands_method) return NULL;
            owner_thread=pthread_self();
            pixel_call=relay_pixels;
            frame_call=send_commands;
        }
        worker_env=e;
        worker_instance=worker;
        egl_timer=set_egl_timer;
    }
    const char *s=data?run(b,(size_t)bytes,a):guest_tap((unsigned char)a[0],(byte*)a+1,size-1);
    pixel_call=NULL;
    frame_call=NULL;
    egl_timer=NULL;
    worker_instance=NULL;
    worker_env=NULL;
    jsize n=strlen(s);
    jbyteArray out=(*e)->NewByteArray(e,n);
    if(out) (*e)->SetByteArrayRegion(e,out,0,n,(const jbyte*)s);
    return out;
}
#endif
