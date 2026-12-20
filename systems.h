// SPDX-License-Identifier: MIT
// Statically linked sqlite and zlib. No Android private platform libraries.
#include "build/deps/sqlite-amalgamation-3500400/sqlite3.h"
#include "build/deps/zlib-1.3.1/zlib.h"
#include <iconv.h>
#include <time.h>
#include <sys/random.h>
#include <pthread.h>
#include <sched.h>
#define SQL_PATH "/usr/lib/libsqlite3.dylib"
#define Z_PATH "/usr/lib/libz.1.dylib"
#define XML_PATH "/usr/lib/libxml2.2.dylib"
#define ICONV_PATH "/usr/lib/libiconv.2.dylib"
#define QUARTZ_PATH "/System/Library/Frameworks/QuartzCore.framework/QuartzCore"
#define CT_PATH "/System/Library/Frameworks/CoreText.framework/CoreText"
#define IO_PATH "/System/Library/Frameworks/ImageIO.framework/ImageIO"

// Only SQLite's built-in in-memory pager may open a database.
static int no_file(sqlite3_vfs *v,const char *name,sqlite3_file *f,int flags,int *out){
    (void)v;(void)name;(void)flags;(void)out;f->pMethods=NULL;return SQLITE_CANTOPEN;
}
static int no_path(sqlite3_vfs *v,const char *name,int size,char *out){
    (void)v;(void)name;(void)size;(void)out;return SQLITE_CANTOPEN;
}
static int no_access(sqlite3_vfs *v,const char *name,int flags,int *out){
    (void)v;(void)name;(void)flags;*out=0;return SQLITE_OK;
}
static int no_delete(sqlite3_vfs *v,const char *name,int sync){
    (void)v;(void)name;(void)sync;return SQLITE_IOERR_DELETE;
}
static int sql_random(sqlite3_vfs *v,int size,char *out){
    (void)v;
    ssize_t n=getrandom(out,size,0);
    return n<0?0:(int)n;
}
static int sql_time(sqlite3_vfs *v,sqlite3_int64 *ms){
    (void)v;
    struct timespec t;
    if(clock_gettime(CLOCK_REALTIME,&t)) return SQLITE_ERROR;
    *ms=210866760000000LL+t.tv_sec*1000LL+t.tv_nsec/1000000;
    return SQLITE_OK;
}
static int sql_sleep(sqlite3_vfs *v,int us){
    (void)v;
    struct timespec t={us/1000000,(us%1000000)*1000};
    return nanosleep(&t,NULL)?0:us;
}
int sqlite3_os_init(void){
    static sqlite3_vfs vfs={.iVersion=2,.szOsFile=sizeof(sqlite3_file),.mxPathname=512,
        .zName="pocket",.xOpen=no_file,.xAccess=no_access,.xDelete=no_delete,.xFullPathname=no_path,.xRandomness=sql_random,
        .xCurrentTimeInt64=sql_time,.xSleep=sql_sleep};
    return sqlite3_vfs_register(&vfs,1);
}
int sqlite3_os_end(void){return SQLITE_OK;}
static int memory_db(const char *name,sqlite3 **db){
    if(!db) return SQLITE_MISUSE;
    *db=NULL;
    if(!name || strcmp(name,":memory:")) return SQLITE_CANTOPEN;
    return sqlite3_open(name,db);
}
static double media_time(void){
    struct timespec t;
    if(clock_gettime(CLOCK_MONOTONIC,&t)) return 0;
    return (double)t.tv_sec+(double)t.tv_nsec/1e9;
}
// Some Bionic versions feed mbrtoc32's zero result for U+0000 directly
// into the input cursor. Split UTF-8 at NUL so every byte is consumed once.
typedef struct { iconv_t handle; unsigned zero_width; } TextConverter;
static int encoding_is(const char *s,const char *name){
    for(;*s;s++){
        if(*s=='-' || *s=='_' || *s==' ') continue;
        int c=*s;
        if(c>='a' && c<='z') c-='a'-'A';
        if(!*name || c!=*name++) return 0;
    }
    return !*name;
}
static TextConverter *text_open(const char *to,const char *from){
    TextConverter *c=malloc(sizeof *c);
    if(!c) return (void*)-1;
    c->handle=iconv_open(to,from);
    if(c->handle==(iconv_t)-1){free(c);return (void*)-1;}
    c->zero_width=0;
    if(encoding_is(from,"UTF8")){
        if(encoding_is(to,"UTF8") || encoding_is(to,"ASCII") || encoding_is(to,"USASCII")) c->zero_width=1;
        if(encoding_is(to,"UTF16LE") || encoding_is(to,"UTF16BE")) c->zero_width=2;
        if(encoding_is(to,"UTF32LE") || encoding_is(to,"UTF32BE")) c->zero_width=4;
    }
    return c;
}
static int text_close(TextConverter *c){
    int result=iconv_close(c->handle);
    free(c);
    return result;
}
static size_t text_convert(TextConverter *c,char **src,size_t *left,char **dst,size_t *space){
    if(!src || !*src) return iconv(c->handle,NULL,NULL,dst,space);
    if(!c->zero_width) return iconv(c->handle,src,left,dst,space);
    size_t converted=0;
    while(*left){
        char *zero=memchr(*src,0,*left);
        size_t chunk=zero?(size_t)(zero-*src):*left;
        if(chunk){
            size_t remaining=chunk;
            size_t count=iconv(c->handle,src,&remaining,dst,space);
            *left-=chunk-remaining;
            if(count==(size_t)-1 || remaining) return (size_t)-1;
            converted+=count;
        }
        if(!zero) break;
        if(*space<c->zero_width){
            // Let the platform set E2BIG without feeding it a zero byte.
            char ch='A',*probe=&ch;
            size_t n=1;
            return iconv(c->handle,&probe,&n,dst,space);
        }
        memset(*dst,0,c->zero_width);
        *dst+=c->zero_width;
        *space-=c->zero_width;
        ++*src;
        --*left;
    }
    return converted;
}

static int xml_len(const char *s){return s?(int)strlen(s):0;}
static int xml_compare(const char *a,const char *b){return a==b?0:!a?-1:!b?1:strcmp(a,b);}
static int xml_equal(const char *a,const char *b){return !xml_compare(a,b);}
static char *xml_dup(const char *s){
    if(!s) return NULL;
    size_t n=strlen(s)+1;
    char *result=malloc(n);
    return result?memcpy(result,s,n):NULL;
}
static void (*xml_free_ptr)(void *)=free;

// CTFont and CGImageSource are opaque session objects. Only expose metadata.
static Object *font_create(Object *name,double size,const void *matrix){
    if(!name || matrix || !(size>=0) || size>65536) return NULL;
    Object *o=make(CUSTOM);
    if(o){o->value=retain(name);double points=size?size:12;memcpy(o->ivars,&points,sizeof points);}
    return o;
}
static double font_size(Object *o){double size;memcpy(&size,o->ivars,sizeof size);return size;}
static Object *font_name(Object *o){return retain(o->value);}
// CFData buffers live in the worker arena and are bounded across the session.
static Object data_marker;
static Object *cf_data(const void *allocator,const byte *p,intptr_t n){
    static size_t total;
    if(allocator || n<0 || (size_t)n>(8u<<20)-total || (!p && n)) return NULL;
    Object *o=make(CUSTOM);
    if(!o) return NULL;
    byte *data=raw_storage(n,15);
    if(!data) return NULL;
    if(n) memcpy(data,p,n);
    total+=n;
    o->raw_class=&data_marker;
    memcpy(o->ivars,&data,sizeof data);
    o->count=(unsigned)n;
    return o;
}
static u32 png_word(const byte *p){return __builtin_bswap32(word(p));}
static Object *image_source(Object *data,Object *options){
    if(options || !owned(data) || data->raw_class!=&data_marker || data->count<45) return NULL;
    const byte *p;
    memcpy(&p,data->ivars,sizeof p);
    if(memcmp(p,"\211PNG\r\n\032\n\0\0\0\rIHDR",16) || !png_word(p+16) || !png_word(p+20)) return NULL;
    unsigned pos=8;
    int pixels_seen=0;
    while(data->count-pos>=12){
        u32 n=png_word(p+pos);
        const byte *type=p+pos+4;
        if(n>data->count-pos-12 || crc32(0,type,n+4)!=png_word(type+4+n)) return NULL;
        if(!memcmp(type,"acTL",4)) return NULL;
        if(!memcmp(type,"IDAT",4) && n) pixels_seen=1;
        if(!memcmp(type,"IEND",4)){
            if(n || !pixels_seen) return NULL;
            Object *o=make(CUSTOM);
            if(o){o->value=retain(data);o->count=1;}
            return o;
        }
        pos+=12+n;
    }
    return NULL;
}
static size_t image_count(Object *source){return source->count;}
static Object *image_type(Object *source){
    static Object png={.kind=STRING,.text="public.png"};
    return source?&png:NULL;
}
#define EXPORT(fn) if(!strcmp(sym,"_" #fn)) return (uintptr_t)fn
static uintptr_t services(const char *path,const char *sym){
    if(!strcmp(path,Z_PATH)){
        EXPORT(compress);EXPORT(compress2);EXPORT(compressBound);EXPORT(uncompress);
        EXPORT(crc32);EXPORT(adler32);EXPORT(zlibVersion);
    } else if(!strcmp(path,SQL_PATH)){
        if(!strcmp(sym,"_sqlite3_open")) return (uintptr_t)memory_db;
        EXPORT(sqlite3_close);EXPORT(sqlite3_close_v2);EXPORT(sqlite3_exec);EXPORT(sqlite3_prepare_v2);
        EXPORT(sqlite3_step);EXPORT(sqlite3_reset);EXPORT(sqlite3_finalize);EXPORT(sqlite3_errmsg);
        EXPORT(sqlite3_bind_int);EXPORT(sqlite3_bind_int64);EXPORT(sqlite3_bind_text);EXPORT(sqlite3_bind_null);
        EXPORT(sqlite3_column_int);EXPORT(sqlite3_column_int64);EXPORT(sqlite3_column_text);
        EXPORT(sqlite3_column_count);EXPORT(sqlite3_changes);EXPORT(sqlite3_free);EXPORT(sqlite3_libversion);
    } else if(!strcmp(path,ICONV_PATH)){
        if(!strcmp(sym,"_iconv_open") || !strcmp(sym,"_libiconv_open")) return (uintptr_t)text_open;
        if(!strcmp(sym,"_iconv") || !strcmp(sym,"_libiconv")) return (uintptr_t)text_convert;
        if(!strcmp(sym,"_iconv_close") || !strcmp(sym,"_libiconv_close")) return (uintptr_t)text_close;
    } else if(!strcmp(path,XML_PATH)){
        if(!strcmp(sym,"_xmlStrlen")) return (uintptr_t)xml_len;
        if(!strcmp(sym,"_xmlStrdup")) return (uintptr_t)xml_dup;
        if(!strcmp(sym,"_xmlStrEqual")) return (uintptr_t)xml_equal;
        if(!strcmp(sym,"_xmlStrcmp")) return (uintptr_t)xml_compare;
        if(!strcmp(sym,"_xmlFree")) return (uintptr_t)&xml_free_ptr;
    } else if(!strcmp(path,QUARTZ_PATH)){
        if(!strcmp(sym,"_CACurrentMediaTime")) return (uintptr_t)media_time;
    } else if(!strcmp(path,CT_PATH)){
        if(!strcmp(sym,"_CTFontCreateWithName")) return (uintptr_t)font_create;
        if(!strcmp(sym,"_CTFontGetSize")) return (uintptr_t)font_size;
        if(!strcmp(sym,"_CTFontCopyPostScriptName")) return (uintptr_t)font_name;
    } else if(!strcmp(path,IO_PATH)){
        if(!strcmp(sym,"_CGImageSourceCreateWithData")) return (uintptr_t)image_source;
        if(!strcmp(sym,"_CGImageSourceGetCount")) return (uintptr_t)image_count;
        if(!strcmp(sym,"_CGImageSourceGetType")) return (uintptr_t)image_type;
    }
    return 0;
}
#undef EXPORT
