// SPDX-License-Identifier: MIT
// Dependency-free, position-independent images. Only exported __text
// functions are linked. The mapping shares the isolated worker's lifetime.
typedef struct {
    const char *name;
    u32 ordinal;
    byte *code;
    unsigned count;
    struct {const char *name; u64 offset;} exports[128];
} Library;
enum { MAX_LIBRARIES=64, MAX_ORDINAL=MAX_LIBRARIES+4 };
static Library libraries[MAX_LIBRARIES];
static unsigned library_count;
static Library *by_ordinal[MAX_ORDINAL+1];

static int load_library(Library *lib,const byte *b,size_t n){
    if(n<32 || word(b)!=0xfeedfacf || word(b+4)!=0x100000c ||
       (word(b+8)&0xffffff)>1 || word(b+12)!=6) return 0;
    u64 end=32ULL+word(b+20), pos=32, bytes=0, start=0, length=0;
    unsigned syms=0,num=0,str=0,size=0,ios=0;
    if(end>n || word(b+16)>256) return 0;
    for(unsigned i=0;i<word(b+16);i++){
        if(!fits(pos,8,end)) return 0;
        const byte *p=b+pos;
        u32 cmd=word(p),len=word(p+4);
        if(len<8 || (len&7) || !fits(pos,len,end)) return 0;
        pos+=len;
        switch(cmd){
        case 0x19:
            if(len<72) return 0;
            if(word(p+60)==1 && !word(p+64)) break;
            if(bytes || word(p+60)!=5 || wide(p+24) || wide(p+40) ||
               len<152 || !word(p+64) || word(p+64)>(len-72)/80) return 0;
            bytes=wide(p+48);
            start=wide(p+104); length=wide(p+112);
            if(bytes>n || start<end || !fits(start,length,bytes) || !(word(p+136)&0x80000000u)) return 0;
            break;
        case 2:
            if(len<24) return 0;
            syms=word(p+8); num=word(p+12); str=word(p+16); size=word(p+20);
            if(num>4096 || !fits(syms,16ULL*num,n) || !fits(str,size,n)) return 0;
            break;
        case 13:{
            if(len<24) return 0;
            u32 off=word(p+8);
            if(off>=len || !memchr(p+off,0,len-off)) return 0;
            lib->name=(const char*)p+off; break;
        }
        case 44: if(len<24 || word(p+16)) return 0; break;
        case 0x32: if(len<24) return 0; ios=word(p+8)==2; break;
        case 0x80000034:
            if(len<16 || word(p+12)<28 || !fits(word(p+8),word(p+12),n) ||
               word(b+word(p+8)+16)) return 0;
            break;
        case 0x80000022:
            if(len<48 || word(p+12)||word(p+20)||word(p+28)||word(p+36)) return 0;
            break;
        case 11: case 27: case 29: case 38: case 41: case 0x80000033: break;
        default: return 0;
        }
    }
    if(!ios || !bytes || !lib->name || pos!=end) return 0;
    for(unsigned i=0;i<num;i++){
        const byte *p=b+syms+16*i;
        if(p[4]!=15 || p[5]!=1) continue;
        u64 addr=wide(p+8);
        if(addr<start || (addr&3) || !fits(addr-start,4,length) ||
           word(p)>=size || !memchr(b+str+word(p),0,size-word(p))) return 0;
        unsigned j=lib->count++;
        if(j>=128) return 0;
        lib->exports[j].name=(const char*)b+str+word(p);
        lib->exports[j].offset=addr;
    }
    byte *code=mmap(NULL,bytes,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0);
    if(code==MAP_FAILED) return 0;
    memcpy(code,b,bytes);
    __builtin___clear_cache((char*)code,(char*)code+bytes);
    if(mprotect(code,bytes,PROT_READ|PROT_EXEC)){munmap(code,bytes);return 0;}
    lib->code=code;
    return 1;
}
static uintptr_t library_symbol(const Library *lib,const char *sym){
    for(unsigned i=0;i<lib->count;i++)
        if(!strcmp(sym,lib->exports[i].name))
            return (uintptr_t)(lib->code+lib->exports[i].offset);
    return 0;
}

// MPD3 has one length. MPD4 adds a count and one length per image.
static int unpack(const byte **data,size_t *size){
    const byte *b=*data;
    if(*size<12 || (word(b)!=0x3344504d && word(b)!=0x3444504d)) return 1;
    int multi=word(b)==0x3444504d;
    unsigned count=multi?word(b+8):1;
    if(!count || count>MAX_LIBRARIES) return 0;
    u64 program=word(b+4),start=multi?12+4*count:12,off=start+program;
    if(off>*size || *size-off>(16u<<20) || program>(64u<<20)) return 0;
    for(unsigned i=0;i<count;i++){
        unsigned len=word(b+(multi?12+4*i:8));
        if(!fits(off,len,*size) || len>(8u<<20)) return 0;
        if(!load_library(&libraries[i],b+off,len)){
            snprintf(output,sizeof output,"Библиотека №%u из %u не поддерживается (порядок импортов @rpath).",i+1,count);
            return 0;
        }
        for(unsigned j=0;j<i;j++) if(!strcmp(libraries[i].name,libraries[j].name)) return 0;
        off+=len;
    }
    if(off!=*size) return 0;
    library_count=count;
    *data=b+start;
    *size=program;
    return 1;
}
