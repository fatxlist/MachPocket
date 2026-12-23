// SPDX-License-Identifier: MIT
// Build as an independent ARM64 executable to check worker-owned references.
#include <assert.h>
#include <iconv.h>
#include <string.h>
#include <errno.h>
// Fail even on glibc if the bridge sends a UTF-8 NUL to the backend.
static size_t checked_iconv(iconv_t cd,char **src,size_t *left,char **dst,size_t *room){
    if(src && *src) assert(!memchr(*src,0,*left));
    return iconv(cd,src,left,dst,room);
}
#define iconv checked_iconv
#define HOST_TEST
#define main runner_main
#include "../runner.c"
#undef main
#undef iconv

static long token;
static int calls;
static void init(void *value){++*(int*)value;}
static void task(void *values,size_t i){
    guest_once(&token,init,&calls);
    ((pthread_t*)values)[i]=pthread_self();
}

int main(void){
    TextConverter *c=text_open("UTF-8","UTF-8");
    assert(c!=(void*)-1);
    char input[]="A\0\0Я🌍",buf[40]={0},*src=input,*dst=buf;
    size_t left=sizeof input,room=1;
    assert(text_convert(c,&src,&left,&dst,&room)==(size_t)-1 && errno==E2BIG);
    assert(left==sizeof input-1 && src==input+1 && dst==buf+1 && room==0);
    room=left;
    assert(text_convert(c,&src,&left,&dst,&room)==0 && !left && !room);
    assert(!memcmp(buf,input,sizeof input) && dst==buf+sizeof input);
    assert(!text_convert(c,NULL,NULL,NULL,NULL));
    char invalid[]={0,(char)0xff};
    src=invalid;dst=buf;left=sizeof invalid;room=sizeof buf;
    assert(text_convert(c,&src,&left,&dst,&room)==(size_t)-1 && errno==EILSEQ);
    assert(src==invalid+1 && left==1 && dst==buf+1);
    assert(!text_close(c));
    puts("UTF-8 embedded and terminal NUL, E2BIG retry and invalid input passed");
    pthread_t workers[4]={0};
    guest_apply(4,NULL,workers,task);
    assert(calls==1 && token==-1 && !pthread_equal(workers[0],workers[1]));
    assert(pthread_equal(workers[0],workers[2]) && pthread_equal(workers[1],workers[3]));
    sqlite3 *db=NULL;
    assert(memory_db("file.db",&db)==SQLITE_CANTOPEN && !db);
    assert(memory_db(":memory:",&db)==SQLITE_OK);
    assert(sqlite3_exec(db,"CREATE TABLE x(v); INSERT INTO x VALUES(1);",NULL,NULL,NULL)==SQLITE_OK);
    assert(sqlite3_exec(db,"ATTACH 'file.db' AS disk",NULL,NULL,NULL)!=SQLITE_OK);
    assert(sqlite3_close(db)==SQLITE_OK);
    assert(!image_source(cf_data(NULL,(const byte*)"short",5),NULL));
    puts("Parallel callbacks, SQLite memory isolation and short image input passed");
    Object *value=make(ROOT);
    assert(error_hold(value)==value && value->references==2);
    error_drop(value);
    assert(!bridge_error && value->references==1);
    Object *button=make(BUTTON),*title=make(STRING);
    window=make(WINDOW);
    message(window,"addSubview:",(uintptr_t)button,0,0);
    message(button,"setTag:",37,0,0);
    assert(message(window,"viewWithTag:",37,0,0)==(uintptr_t)button);
    message(button,"setTitle:forState:",(uintptr_t)title,0,0);
    assert(message(button,"currentTitle",0,0,0)==(uintptr_t)title);
    message(button,"setHidden:",1,0,0);
    assert(message(button,"isHidden",0,0,0) && strstr(snapshot(),"H00 "));
    assert(strstr(tap(0),"H00 ") && !bridge_error);
    puts("UIView tags, visibility and button titles passed");
    message(button,"setUserInteractionEnabled:",0,0,0);
    assert(!message(button,"isUserInteractionEnabled",0,0,0));
    Object *suffix=make(STRING);
    strcpy(title->text,"Dusk");strcpy(suffix->text,".jpg");
    Object *name=(Object*)message(title,"stringByAppendingString:",(uintptr_t)suffix,0,0);
    assert(!strcmp(name->text,"Dusk.jpg") && message(name,"hasPrefix:",(uintptr_t)title,0,0));
    assert(message(name,"hasSuffix:",(uintptr_t)suffix,0,0));
    message(button,"setTitle:forState:",(uintptr_t)name,4,0);
    message(button,"setSelected:",1,0,0);
    assert(message(button,"currentTitle",0,0,0)==(uintptr_t)name && !bridge_error);
    puts("Selection, interaction and NSString composition passed");
    Object *unicode=make(STRING);
    strcpy(unicode->text,"Я🚀!");
    assert(!strcmp(text_of((Object*)message(unicode,"substringFromIndex:",3,0,0)),"!"));
    assert(!strcmp(text_of((Object*)message(unicode,"substringToIndex:",3,0,0)),"Я🚀"));
    Object *field=make(FIELD);
    message(window,"addSubview:",(uintptr_t)field,0,0);
    assert(strstr(guest_tap(0,(byte[]){1,2,'a'},3),"Invalid field data"));
    assert(strstr(guest_tap(0,(byte[]){0,0},2),"Missing text field"));
    assert(strstr(guest_tap(0,(byte[]){1,0,1,0},4),"Invalid field data"));
    assert(strstr(guest_tap(0,(byte[]){1,1,0},3),"Invalid field data"));
    assert(!bridge_error);
    puts("UTF-16 substring boundaries and malformed field events passed");
    Object foreign={0};
    assert(error_hold(&foreign)==NULL && bridge_error && !foreign.references);
    assert(!js_utf8("\xc0\x80") && !js_utf8("\xed\xa0\x80") && !js_utf8("\xf0\x9f"));
    const uint16_t chars[]={0xd800,'A',0};
    PocketString *s=js_new(chars,3);
    char out[8];
    assert(js_copy(s,out,sizeof out)==6 && !memcmp(out,"\xef\xbf\xbd" "A\0",6));
    js_drop(s);
    puts("Error references and UTF conversion edge cases passed");
    return 0;
}
