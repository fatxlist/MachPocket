// SPDX-License-Identifier: MIT
// Darwin ARM64 scalar/array operators and Swift raw storage only.
#include <stdlib.h>
static void *raw_storage(size_t size,size_t mask){
    void *ptr=NULL;
    if(mask==SIZE_MAX) mask=15;
    if(mask>65535 || (mask&(mask+1)) || size>(16u<<20) ||
       posix_memalign(&ptr,mask<15?16:mask+1,size?size:1)){
        bridge_error=1;
        return NULL;
    }
    return ptr;
}
static void *cpp_new(size_t size){return raw_storage(size,15);}
static void sized_delete(void *ptr,size_t size){(void)size;free(ptr);}
static void swift_free(void *ptr,size_t size,size_t mask){(void)size;(void)mask;free(ptr);}

static int system_path(const char *path){
    return !strcmp(path,"/usr/lib/libSystem.B.dylib") ||
        !strcmp(path,"/usr/lib/libobjc.A.dylib") ||
        !strcmp(path,"/System/Library/Frameworks/Foundation.framework/Foundation") ||
        !strcmp(path,"/System/Library/Frameworks/UIKit.framework/UIKit") ||
        !strcmp(path,"/usr/lib/libc++.1.dylib") ||
        !strcmp(path,"/usr/lib/swift/libswiftCore.dylib");
}
static uintptr_t runtime_symbol(const char *path,const char *sym){
    if(!strcmp(path,"/usr/lib/libc++.1.dylib")){
        if(!strcmp(sym,"__Znwm") || !strcmp(sym,"__Znam")) return (uintptr_t)cpp_new;
        if(!strcmp(sym,"__ZdlPv") || !strcmp(sym,"__ZdaPv")) return (uintptr_t)free;
        if(!strcmp(sym,"__ZdlPvm") || !strcmp(sym,"__ZdaPvm")) return (uintptr_t)sized_delete;
        return 0;
    }
    if(!strcmp(path,"/usr/lib/swift/libswiftCore.dylib")){
        if(!strcmp(sym,"_swift_slowAlloc")) return (uintptr_t)raw_storage;
        if(!strcmp(sym,"_swift_slowDealloc")) return (uintptr_t)swift_free;
        return 0;
    }
    return system_path(path)?resolve(sym):0;
}
