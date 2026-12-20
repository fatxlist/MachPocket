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

#include "dylib.h"
#include "metadata.h"

// Import format DYLD_CHAINED_IMPORT and pointers DYLD_CHAINED_PTR_64 / 64_OFFSET.
static int link_image(byte *mem, const byte *f, size_t n, struct segment *seg, unsigned count, unsigned imports) {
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
           !fits(pos,22+pages*2,n) || wide(s+8)!=seg[i].addr-BASE) return 0;
        for(unsigned j=0;j<pages;j++){
            unsigned off=half(s+22+2*j);
            if(off==65535) continue;
            for(;;){
                u64 slot=(u64)j*page+off;
                if((off&3) || off>page-8 || !fits(slot,8,seg[i].bytes)) return 0;
                byte *p=mem+(seg[i].addr-BASE)+slot;
                u64 raw=wide(p), value;
                if(raw>>63){
                    u64 id=raw&0xffffff;
                    if(id>=total || ((raw>>24)&255)) return 0;
                    u32 imp=word(f+im+id*4);
                    u64 name=names+(imp>>9);
                    if(!(imp&255) || (imp&511)>imports || name>=n || !memchr(f+name,0,n-name)) return 0;
                    const char *sym=(const char*)f+name;
                    Library *lib=by_ordinal[imp&255];
                    value=lib?library_symbol(lib,sym):resolve(sym);
                    if(!value){
                        snprintf(output,sizeof output,"Не поддерживается символ %.180s",sym);
                        return 0;
                    }
                } else {
                    u64 target=(raw&0xfffffffffULL)-(fmt==2?BASE:0);
                    if(target>=LIMIT || ((raw>>36)&255)) return 0;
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
    if(!unpack(&b,&n)) return output[0]?output:"Неподдерживаемая структура dylib или Framework.";
    u64 class_offset=0,class_bytes=0;
    if(n<32 || word(b)!=0xfeedfacf || word(b+4)!=0x100000c || (word(b+8)&0xffffff)>1 ||
       word(b+12)!=2 || !(word(b+24)&0x200000)) return "Нужен тонкий ARM64 Mach-O PIE для iOS.";
    u32 commands=word(b+16);
    u64 end=32ULL+word(b+20), pos=32, entry=0, fix=0, len=0, high=BASE;
    int ios=0, encrypted=0, unsupported=0, lib=0;
    struct segment seg[32];
    unsigned count=0;
    const char *bad="Повреждённая или неподдерживаемая структура Mach-O.";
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
        case 12: {
            if(size<24) return bad;
            u32 name=word(p+8);
            if(name>=size || !memchr(p+name,0,size-name)) return bad;
            const char *path=(const char*)p+name;
            ++lib;
            if(lib>MAX_ORDINAL) return bad;
            if(!strncmp(path,"@rpath/",7)){
                for(unsigned j=0;j<library_count;j++)
                    if(!strcmp(path,libraries[j].name)) by_ordinal[lib]=&libraries[j];
                if(!by_ordinal[lib]) return "Встроенная библиотека не найдена по LC_ID_DYLIB.";
                break;
            }
            if((strcmp(path,"/usr/lib/libSystem.B.dylib") &&
                strcmp(path,"/usr/lib/libobjc.A.dylib") &&
                strcmp(path,"/System/Library/Frameworks/Foundation.framework/Foundation") &&
                strcmp(path,"/System/Library/Frameworks/UIKit.framework/UIKit"))) unsupported=1;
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
    if(encrypted) return "Зашифрованный файл. Нужна собственная незашифрованная сборка.";
    if(unsupported) return "Нужны системные библиотеки или функции iOS. Доступна лишь часть UIKit и Foundation, без Swift.";
    if(!ios || pos!=end || entry<end || (entry&3)) return bad;
    int valid=0;
    for(unsigned i=0;i<count;i++)
        if(seg[i].prot==5 && fits(entry,4,seg[i].bytes)) valid=1;
    if(!valid) return bad;
    byte *mem=mmap(NULL,LIMIT,PROT_NONE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0);
    if(mem==MAP_FAILED) return "Недостаточно памяти.";
    const char *result="Android запретил отображение памяти.";
    for(unsigned i=0;i<count;i++){
        struct segment s=seg[i];
        if(!s.prot) continue;
        byte *dst=mem+(s.addr-BASE);
        if(mprotect(dst,s.size,PROT_READ|PROT_WRITE)) goto done;
        memcpy(dst,b+s.offset,s.bytes);
    }
    if(fix && !link_image(mem,b+fix,len,seg,count,lib)){
        result=output[0]?output:"Не поддерживается импорт или формат привязки dyld.";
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
        result="Не поддерживается структура классов Objective-C или сигнатура метода.";
        goto done;
    }
    char name[]="MachPocket", *argv[]={name,*arg?arg:NULL,NULL}, *empty[]={NULL};
    typedef int (*Start)(int,char**,char**,char**);
    int status=((Start)(mem+entry))(*arg?2:1,argv,empty,empty);
    if(bridge_error){result=bridge_reason();goto done;}
    if(window && !status) return snapshot(); // Retain code for target/action until worker exits.

    if(used<sizeof output-64) snprintf(output+used,sizeof output-used,"\nmain → %d",status);
    result=output;
done:
    munmap(mem,LIMIT);
    return result;
}
#ifdef HOST_TEST
int main(int argc,char **argv){
    static byte data[80*1024*1024+12+4*MAX_LIBRARIES];
    size_t n=fread(data,1,sizeof data,stdin);
    puts(run(data,n,argc>1?argv[1]:""));
    for(int i=2;i<argc;i++) puts(tap(argv[i][0]-'0'));
}
#else
#include <jni.h>
JNIEXPORT jbyteArray JNICALL Java_dev_machpocket_Worker_execute(JNIEnv *e,jclass cls,jbyteArray data,jbyteArray arg){
    (void)cls;
    jbyte *b=(*e)->GetByteArrayElements(e,data,NULL);
    if(!b) return NULL;
    char a[257]={0};
    int size=(*e)->GetArrayLength(e,arg);
    (*e)->GetByteArrayRegion(e,arg,0,size>256?256:size,(jbyte*)a);
    int bytes=(*e)->GetArrayLength(e,data);
    const char *s=bytes>1?run((const byte*)b,bytes,a):tap((unsigned char)a[0]);
    (*e)->ReleaseByteArrayElements(e,data,b,JNI_ABORT);
    jsize n=strlen(s);
    jbyteArray out=(*e)->NewByteArray(e,n);
    if(out) (*e)->SetByteArrayRegion(e,out,0,n,(const jbyte*)s);
    return out;
}
#endif
