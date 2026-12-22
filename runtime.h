// SPDX-License-Identifier: MIT
// Darwin ARM64 scalar/array operators and selected Swift runtime calls.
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

#include "jsstring.h"
#include "core.h"
// Darwin uses a pointer-sized dispatch_once predicate with all bits set on completion.
#include "systems.h"
#include "media.h"
#include "gles.h"
static void guest_once(intptr_t *token,void (*fn)(void *),void *context){
    intptr_t owner=(intptr_t)pthread_self();
    intptr_t expected=0;
    if(__atomic_compare_exchange_n(token,&expected,owner,0,__ATOMIC_ACQ_REL,__ATOMIC_ACQUIRE)){
        fn(context);
        __atomic_store_n(token,-1,__ATOMIC_RELEASE);
    } else if(expected==owner){
        bridge_error=1;
        snprintf(method_error,sizeof method_error,"Invalid or re-entrant call to swift_once.");
    } else {
        while(__atomic_load_n(token,__ATOMIC_ACQUIRE)!=-1) sched_yield();
    }
}
typedef struct {void (*fn)(void *,size_t);void *context;size_t count;} Apply;
static void *odd_iterations(void *opaque){
    Apply *job=opaque;
    for(size_t i=1;i<job->count;i+=2) job->fn(job->context,i);
    return NULL;
}
// Synchronous dispatch_apply_f with automatic queue, for independent CPU work.
static void guest_apply(size_t count,void *queue,void *context,void (*fn)(void *,size_t)){
    if(queue || !fn || count>1000000){
        bridge_error=1;
        snprintf(method_error,sizeof method_error,"dispatch_apply_f requires the automatic queue and at most 1,000,000 iterations.");
        return;
    }
    pthread_t thread;
    Apply job={fn,context,count};
    int parallel=count>1 && !pthread_create(&thread,NULL,odd_iterations,&job);
    for(size_t i=0;i<count;i+=parallel?2:1) fn(context,i);
    if(parallel) pthread_join(thread,NULL);
}
typedef struct {intptr_t major,minor,patch;} GuestVersion;
static GuestVersion guest_version(void){return (GuestVersion){15,0,0};}
static Object *error_hold(Object *o){
    if(o && !owned(o)){
        bridge_error=1;
        snprintf(method_error,sizeof method_error,"Unsupported native Swift object.");
        return NULL;
    }
    return retain(o);
}
static void error_drop(Object *o){
    if(o && !owned(o)){error_hold(o);return;}
    release(o);
}

static int service_path(const char *path){
    return !strcmp(path,SQL_PATH) || !strcmp(path,Z_PATH) || !strcmp(path,ICONV_PATH) ||
        !strcmp(path,XML_PATH) || !strcmp(path,QUARTZ_PATH) || !strcmp(path,CT_PATH) || !strcmp(path,IO_PATH);
}
static int system_path(const char *path){
    return !strcmp(path,GL_PATH) || !strcmp(path,CM_PATH) || !strcmp(path,SWIFT_FOUNDATION) ||
        !strcmp(path,SWIFT_CONCURRENCY) || service_path(path) || !strcmp(path,CF_PATH) || !strcmp(path,CG_PATH) || !strcmp(path,JSC_PATH) || !strcmp(path,"/usr/lib/libSystem.B.dylib") ||
        !strcmp(path,"/usr/lib/libobjc.A.dylib") ||
        !strcmp(path,"/System/Library/Frameworks/Foundation.framework/Foundation") ||
        !strcmp(path,"/System/Library/Frameworks/UIKit.framework/UIKit") ||
        !strcmp(path,"/usr/lib/libc++.1.dylib") ||
        !strcmp(path,"/usr/lib/swift/libswiftCore.dylib");
}
// MachPocket extension for relay guests. Coordinates in a 512 pt square,
// origin at the top left. One snapshot arrives with each presented frame.
static uint64_t touch_state;
static int poll_touch(int *x,int *y){
    if(x) *x=(touch_state>>2)&1023;
    if(y) *y=(touch_state>>12)&1023;
    return (touch_state&(1u<<22))?-1:!!(touch_state&2);
}
static int poll_pair(int *xy,float *aspect){
    if(xy){
        xy[0]=(touch_state>>2)&1023; xy[1]=(touch_state>>12)&1023;
        xy[2]=(touch_state>>24)&1023; xy[3]=(touch_state>>34)&1023;
    }
    unsigned ratio=(touch_state>>44)&65535;
    if(aspect) *aspect=ratio?ratio/4096.f:1.f;
    if(touch_state&(1u<<22)) return -1;
    return (touch_state&(1u<<23))?2:!!(touch_state&2);
}
static uintptr_t runtime_symbol(const char *path,const char *sym){
    if(!strcmp(path,"/System/Library/Frameworks/UIKit.framework/UIKit") &&
       !strcmp(sym,"_MPPollTouch")) return (uintptr_t)poll_touch;
    if(!strcmp(path,"/System/Library/Frameworks/UIKit.framework/UIKit")){
        if(!strcmp(sym,"_MPPollTouches")) return (uintptr_t)poll_pair;
        if(!strcmp(sym,"_MPTextureNamed")) return (uintptr_t)bundle_texture;
    }
    if(!strcmp(path,GL_PATH)) return gl_symbol(sym);
    if(!strcmp(path,CM_PATH)) return media_symbol(sym);
    if(!strcmp(path,SWIFT_FOUNDATION) || !strcmp(path,SWIFT_CONCURRENCY)) return swift_overlay(path,sym);
    if(!strcmp(path,CF_PATH) && !strcmp(sym,"_kCFAllocatorNull")) return (uintptr_t)&null_allocator;
    if(!strcmp(path,CF_PATH) && !strcmp(sym,"_CFAbsoluteTimeGetCurrent")) return (uintptr_t)reference_now;
    if(service_path(path)) return services(path,sym);
    if(!strcmp(path,"/usr/lib/libSystem.B.dylib") && !strcmp(sym,"_dispatch_apply_f")) return (uintptr_t)guest_apply;
    if(!strcmp(path,CF_PATH) && !strcmp(sym,"_CFDataCreate")) return (uintptr_t)cf_data;
    if(!strcmp(path,CF_PATH)) return cf_symbol(sym);
    if(!strcmp(path,CG_PATH)) return cg_symbol(sym);
    if(!strcmp(path,JSC_PATH)) return js_symbol(sym);
    if(!strcmp(path,"/usr/lib/libc++.1.dylib")){
        if(!strcmp(sym,"__Znwm") || !strcmp(sym,"__Znam")) return (uintptr_t)cpp_new;
        if(!strcmp(sym,"__ZdlPv") || !strcmp(sym,"__ZdaPv")) return (uintptr_t)free;
        if(!strcmp(sym,"__ZdlPvm") || !strcmp(sym,"__ZdaPvm")) return (uintptr_t)sized_delete;
        return 0;
    }
    if(!strcmp(path,"/usr/lib/swift/libswiftCore.dylib")){
        if(!strcmp(sym,"_swift_retain")) return (uintptr_t)error_hold;
        if(!strcmp(sym,"_swift_release")) return (uintptr_t)error_drop;
        if(!strcmp(sym,"_swift_once")) return (uintptr_t)guest_once;
        if(!strcmp(sym,"__swift_stdlib_operatingSystemVersion")) return (uintptr_t)guest_version;
        if(!strcmp(sym,"_swift_errorRetain")) return (uintptr_t)error_hold;
        if(!strcmp(sym,"_swift_errorRelease")) return (uintptr_t)error_drop;
        if(!strcmp(sym,"_swift_slowAlloc")) return (uintptr_t)raw_storage;
        if(!strcmp(sym,"_swift_slowDealloc")) return (uintptr_t)swift_free;
        return 0;
    }
    return system_path(path)?resolve(sym):0;
}
