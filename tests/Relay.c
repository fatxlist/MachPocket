// SPDX-License-Identifier: MIT
// iOS ARM64 ABI smoke test. Return code identifies the failed stage.
typedef unsigned long Size;
extern int puts(const char *),strcmp(const char *,const char *);
extern int compress(void *,Size *,const void *,Size),uncompress(void *,Size *,const void *,Size);
extern int sqlite3_open(const char *,void **),sqlite3_close(void *),sqlite3_column_int(void *,int);
extern int sqlite3_prepare_v2(void *,const char *,int,void **,const char **);
extern int sqlite3_step(void *),sqlite3_finalize(void *);
extern void *iconv_open(const char *,const char *);
extern Size iconv(void *,char **,Size *,char **,Size *);
extern int iconv_close(void *);
extern char *xmlStrdup(const char *);
extern int xmlStrEqual(const char *,const char *),xmlStrlen(const char *);
extern void (*xmlFree)(void *);
extern double CACurrentMediaTime(void);
extern void *CFStringCreateWithCString(void *,const char *,unsigned);
extern void *CFDataCreate(void *,const unsigned char *,long);
extern unsigned char CFStringGetCString(void *,char *,long,unsigned);
extern void *CTFontCreateWithName(void *,double,void *),*CTFontCopyPostScriptName(void *);
extern double CTFontGetSize(void *);
extern void *CGImageSourceCreateWithData(void *,void *),*CGImageSourceGetType(void *);
extern Size CGImageSourceGetCount(void *);
extern void swift_once(long *,void (*)(void *),void *);
extern void dispatch_apply_f(Size,void *,void *,void (*)(void *,Size));
extern int sparse(void);
static long token;
static int calls;
static void init(void *value){++*(int*)value;}
static void task(void *values,Size i){
    swift_once(&token,init,&calls);
    ((int*)values)[i]=i+calls;
}
#include "pixel.h"
int main(void){
    double start=CACurrentMediaTime();
    int values[32];
    dispatch_apply_f(32,0,values,task);
    for(Size i=0;i<32;i++) if(values[i]!=(int)i+1 || calls!=1) return 1;
    char packed[128],plain[128];
    const char message[]="Relay / ARM64";
    Size len=128,cap=128;
    if(compress(packed,&len,message,sizeof message) || uncompress(plain,&cap,packed,len) ||
       cap!=sizeof message || strcmp(message,plain)) return 2;
    void *db=0,*stmt=0;
    if(sqlite3_open(":memory:",&db) || sqlite3_prepare_v2(db,"SELECT 8 * 10",-1,&stmt,0) ||
       sqlite3_step(stmt)!=100 || sqlite3_column_int(stmt,0)!=80 ||
       sqlite3_finalize(stmt) || sqlite3_close(db)) return 3;
    char *p=plain,*q=packed;
    void *conv=iconv_open("UTF-8","UTF-8");
    len=128;
    if(conv==(void*)-1 || iconv(conv,&p,&cap,&q,&len) || cap || iconv_close(conv) || strcmp(packed,message)) return 4;
    char *copy=xmlStrdup(packed);
    if(!copy || !xmlStrEqual(copy,message) || xmlStrlen(copy)!=sizeof message-1) return 5;
    xmlFree(copy);
    void *name=CFStringCreateWithCString(0,"Helvetica",0x08000100);
    void *font=CTFontCreateWithName(name,17,0);
    if(!font || CTFontGetSize(font)!=17 || !CFStringGetCString(CTFontCopyPostScriptName(font),plain,128,0x08000100) ||
       strcmp(plain,"Helvetica")) return 6;
    void *data=CFDataCreate(0,pixel,sizeof pixel);
    void *src=CGImageSourceCreateWithData(data,0);
    if(!src || CGImageSourceGetCount(src)!=1 ||
       !CFStringGetCString(CGImageSourceGetType(src),plain,128,0x08000100) || strcmp(plain,"public.png")) return 7;
    if(CACurrentMediaTime()<start || sparse()!=80) return 8;
    puts(message);
    return 80;
}
