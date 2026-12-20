// SPDX-License-Identifier: MIT
// Build as an independent ARM64 executable to check worker-owned references.
#define HOST_TEST
#define main runner_main
#include "../runner.c"
#undef main
#include <assert.h>

static long token;
static int calls;
static void init(void *value){++*(int*)value;}
static void task(void *values,size_t i){
    guest_once(&token,init,&calls);
    ((pthread_t*)values)[i]=pthread_self();
}

int main(void){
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
