// SPDX-License-Identifier: MIT
// Build as an independent ARM64 executable to check worker-owned references.
#define HOST_TEST
#define main runner_main
#include "../runner.c"
#undef main
#include <assert.h>

int main(void){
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
