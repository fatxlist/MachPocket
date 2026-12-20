// SPDX-License-Identifier: MIT
// Position-independent images with optional chained imports. Only exported __text
// functions are linked. The mapping shares the isolated worker's lifetime.
// Discard only clean, file-backed source pages after copying. Metadata
// referenced during linking can fault back in from the immutable file.
static int mapped_input;
static void copy_segment(byte *dst,const byte *src,size_t bytes){
    const size_t chunk=4*1024*1024;
    if(!mapped_input || bytes<chunk){ memcpy(dst,src,bytes); return; }
    while(bytes){
        size_t n=bytes>chunk?chunk:bytes;
        memcpy(dst,src,n);
        uintptr_t start=((uintptr_t)src+16383)&~(uintptr_t)16383;
        uintptr_t end=(uintptr_t)(src+n)&~(uintptr_t)16383;
        if(end>start) (void)madvise((void*)start,end-start,MADV_DONTNEED);
        src+=n; dst+=n; bytes-=n;
    }
}
enum { MAX_LIBRARIES=64, MAX_ORDINAL=253 };
typedef struct {
    const char *path[MAX_ORDINAL+1];
    unsigned count;
} Imports;
static int link_image(byte *,const byte *,size_t,struct segment *,unsigned,const Imports *,u64,u64);
typedef struct {
    Imports imports;
    struct segment seg[32];
    unsigned segments;
    const byte *fix;
    size_t fix_size;
    u64 extent;
    const char *name;

    byte *code;
    unsigned count;
    struct {const char *name; u64 offset;} exports[128];
} Library;

static Library libraries[MAX_LIBRARIES];
static unsigned library_count;
static Library *library_lookup(const char *path){
    for(unsigned j=0;j<library_count;j++)
        if(!strcmp(path,libraries[j].name)) return &libraries[j];
    return NULL;
}

static int load_library(Library *lib,const byte *b,size_t n){
    if(n<32 || word(b)!=0xfeedfacf || word(b+4)!=0x100000c ||
       (word(b+8)&0xffffff)>1 || word(b+12)!=6) return 0;
    u64 end=32ULL+word(b+20), pos=32, bytes=0, start=0, length=0;
    unsigned syms=0,num=0,str=0,size=0,ios=0;
    u64 initialized=0;
    if(end>n || word(b+16)>256) return 0;
    for(unsigned i=0;i<word(b+16);i++){
        if(!fits(pos,8,end)) return 0;
        const byte *p=b+pos;
        u32 cmd=word(p),len=word(p+4);
        if(len<8 || (len&7) || !fits(pos,len,end)) return 0;
        pos+=len;
        switch(cmd){
        case 12: case 0x80000018:{
            if(len<24 || lib->imports.count>=MAX_ORDINAL) return 0;
            u32 off=word(p+8);
            if(off<24 || off>=len || !memchr(p+off,0,len-off)) return 0;
            const char *path=(const char*)p+off;
            if(cmd==12 && !system_path(path) && strncmp(path,"@rpath/",7)) return 0;
            lib->imports.path[++lib->imports.count]=path;
            break;
        }
        case 0x8000001c: break;
        case 0x19:{
            if(len<72 || lib->segments>=32 || word(p+64)>(len-72)/80) return 0;
            struct segment seg={wide(p+24),wide(p+32),wide(p+40),wide(p+48),word(p+60)};
            lib->seg[lib->segments++]=seg;
            if(seg.prot==1 && !word(p+64)) break;
            if(seg.addr<lib->extent || (seg.addr&16383) || !seg.size ||
               !fits(seg.addr,seg.size,512u<<20) || seg.bytes>seg.size ||
               !fits(seg.offset,seg.bytes,n)) return 0;
            lib->extent=seg.addr+seg.size;
            initialized+=seg.bytes;
            for(unsigned k=0;k<word(p+64);k++){
                u32 type=word(p+72+80*k+64)&255;
                if(type==9 || type==10 || (type>=17 && type<=22)) return 0;
            }
            if(seg.prot==3 && bytes) break;
            if(seg.size!=seg.bytes || bytes || word(p+60)!=5 || wide(p+24) || wide(p+40) ||
               len<152 || !word(p+64) || word(p+64)>(len-72)/80) return 0;
            bytes=wide(p+48);
            start=wide(p+104); length=wide(p+112);
            if(bytes>n || start<end || !fits(start,length,bytes) || !(word(p+136)&0x80000000u)) return 0;
            break;
        }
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
               lib->fix) return 0;
            lib->fix=b+word(p+8);
            lib->fix_size=word(p+12);
            break;
        case 0x80000022:
            if(len<48 || word(p+12)||word(p+20)||word(p+28)||word(p+36)) return 0;
            break;
        case 11: case 27: case 29: case 38: case 41: case 0x80000033: break;
        default: return 0;
        }
    }
    if((lib->imports.count && !lib->fix) || !ios || !bytes || !lib->name || pos!=end) return 0;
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
    static u64 mapped,reserved;
    if(lib->extent>(512u<<20)-reserved) return 0;
    reserved+=lib->extent;
    if(initialized>(128u<<20)-mapped){
        snprintf(output,sizeof output,"Initialized library segments exceed 128 MiB.");
        return 0;
    }
    mapped+=initialized;
    byte *code=mmap(NULL,lib->extent,PROT_NONE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0);
    if(code==MAP_FAILED) return 0;
    for(unsigned i=0;i<lib->segments;i++){
        struct segment s=lib->seg[i];
        if(s.prot==1) continue;
        if(mprotect(code+s.addr,s.size,PROT_READ|PROT_WRITE)){
            munmap(code,lib->extent);
            return 0;
        }
        // Anonymous pages after the initialized prefix remain demand-zero.
        if(s.bytes) copy_segment(code+s.addr,b+s.offset,s.bytes);
    }
    __builtin___clear_cache((char*)code,(char*)code+bytes);
    if(mprotect(code,bytes,PROT_READ|PROT_EXEC)){munmap(code,lib->extent);return 0;}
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
    if(off>*size || *size-off>(1024u<<20) || program>(64u<<20)) return 0;
    for(unsigned i=0;i<count;i++){
        unsigned len=word(b+(multi?12+4*i:8));
        if(!fits(off,len,*size) || len>(1024u<<20)) return 0;
        if(!load_library(&libraries[i],b+off,len)){
            if(!output[0]) snprintf(output,sizeof output,"Library #%u of %u is unsupported (see list in report).",i+1,count);
            return 0;
        }
        for(unsigned j=0;j<i;j++) if(!strcmp(libraries[i].name,libraries[j].name)) return 0;
        off+=len;
    }
    if(off!=*size) return 0;
    library_count=count;
    // Resolve only after all exports have addresses, including forward references.
    for(unsigned i=0;i<count;i++){
        Library *lib=&libraries[i];
        if(lib->fix && !link_image(lib->code,lib->fix,lib->fix_size,lib->seg,lib->segments,
                                   &lib->imports,0,lib->extent)) return 0;
    }
    *data=b+start;
    *size=program;
    return 1;
}
