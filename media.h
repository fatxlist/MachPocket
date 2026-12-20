// SPDX-License-Identifier: MIT
// Numeric CMTime and contiguous, session-owned or explicitly borrowed CMBlockBuffer.
#define CM_PATH "/System/Library/Frameworks/CoreMedia.framework/CoreMedia"
#define SWIFT_FOUNDATION "/usr/lib/swift/libswiftFoundation.dylib"
#define SWIFT_CONCURRENCY "/usr/lib/swift/libswift_Concurrency.dylib"
typedef struct {int64_t value; int32_t scale; u32 flags; int64_t epoch;} MediaTime;
static const MediaTime time_zero={0,1,1,0},time_invalid={0};
static MediaTime time_make(int64_t value,int32_t scale,int64_t epoch){
    return scale>0?(MediaTime){value,scale,1,epoch}:time_invalid;
}
static MediaTime time_simple(int64_t value,int32_t scale){return time_make(value,scale,0);}
static int numeric(MediaTime t){return t.scale>0 && (t.flags&~2u)==1;}
static double time_seconds(MediaTime t){
    return numeric(t)?(double)t.value/t.scale:__builtin_nan("");
}
static int time_compare(MediaTime a,MediaTime b){
    if(!numeric(a) || !numeric(b)){
        bridge_error=1;
        snprintf(method_error,sizeof method_error,"CMTimeCompare requires numeric times.");
        return 0;
    }
    if(a.epoch!=b.epoch) return a.epoch<b.epoch?-1:1;
    __int128 x=(__int128)a.value*b.scale,y=(__int128)b.value*a.scale;
    return (x>y)-(x<y);
}
typedef struct {byte *data;size_t length;} Block;
static Object block_marker,allocator_marker;
static Object *null_allocator=&allocator_marker;
static Block block_info(Object *o){
    Block b={0};
    if(owned(o) && o->raw_class==&block_marker) memcpy(&b,o->ivars,sizeof b);
    return b;
}
static int block_create(void *allocator,void *memory,size_t capacity,void *owner,
                        void *custom,size_t offset,size_t length,u32 flags,Object **result){
    static size_t allocated_bytes;
    if(!result) return -12705;
    *result=NULL;
    if(allocator || custom || flags || !length || offset>capacity || length>capacity-offset ||
       (memory?owner!=null_allocator:owner!=NULL)) return -12705;
    if(!memory){
        if(capacity>(16u<<20)-allocated_bytes) return -12701;
        memory=raw_storage(capacity,15);
        if(!memory) return -12701;
        allocated_bytes+=capacity;
        memset(memory,0,capacity);
    }
    Object *o=make(CUSTOM);
    if(!o) return -12700;
    Block b={(byte*)memory+offset,length};
    o->raw_class=&block_marker;
    memcpy(o->ivars,&b,sizeof b);
    *result=o;
    return 0;
}
static size_t block_length(Object *o){return block_info(o).length;}
static int block_pointer(Object *o,size_t offset,size_t *contiguous,size_t *total,byte **out){
    Block b=block_info(o);
    if(!b.data || offset>=b.length) return -12703;
    if(contiguous) *contiguous=b.length-offset;
    if(total) *total=b.length;
    if(out) *out=b.data+offset;
    return 0;
}
static int block_copy(Object *o,size_t offset,size_t size,void *dst){
    Block b=block_info(o);
    if(!b.data || !dst || offset>b.length || size>b.length-offset) return -12704;
    memmove(dst,b.data+offset,size);
    return 0;
}
static int block_replace(const void *src,Object *o,size_t offset,size_t size){
    Block b=block_info(o);
    if(!b.data || !src || offset>b.length || size>b.length-offset) return -12704;
    memmove(b.data+offset,src,size);
    return 0;
}
static uintptr_t media_symbol(const char *sym){
#define MEDIA(name,fn) if(!strcmp(sym,"_" #name)) return (uintptr_t)fn
    MEDIA(CMTimeMake,time_simple);
    MEDIA(CMTimeMakeWithEpoch,time_make);
    MEDIA(CMTimeGetSeconds,time_seconds);
    MEDIA(CMTimeCompare,time_compare);
    MEDIA(kCMTimeZero,&time_zero);
    MEDIA(kCMTimeInvalid,&time_invalid);
    MEDIA(CMBlockBufferCreateWithMemoryBlock,block_create);
    MEDIA(CMBlockBufferCopyDataBytes,block_copy);
    MEDIA(CMBlockBufferGetDataPointer,block_pointer);
    MEDIA(CMBlockBufferGetDataLength,block_length);
    MEDIA(CMBlockBufferReplaceDataBytes,block_replace);
#undef MEDIA
    return 0;
}

// Swift's synchronous fallback allocator uses LIFO lifetimes. No async tasks
// are scheduled here. Separate stacks prevent dispatch_apply workers racing.
typedef struct TaskSlot {struct TaskSlot *prev;size_t total;} TaskSlot;
static pthread_key_t slot_key;
static pthread_once_t slot_once=PTHREAD_ONCE_INIT;
static int slot_failure;
static void drain_slots(void *ptr){
    TaskSlot *top=ptr;
    while(top){TaskSlot *prev=top->prev;free(top);top=prev;}
}
static void init_slots(void){slot_failure=pthread_key_create(&slot_key,drain_slots);}
static void *task_allocate(size_t size){
    pthread_once(&slot_once,init_slots);
    if(slot_failure) return NULL;
    TaskSlot *prev=pthread_getspecific(slot_key);
    size_t total=prev?prev->total:0;
    if(total>(16u<<20)-sizeof(TaskSlot) || size>(16u<<20)-total-sizeof(TaskSlot)) return NULL;
    TaskSlot *slot=raw_storage(size+sizeof(TaskSlot),15);
    if(!slot) return NULL;
    *slot=(TaskSlot){prev,total+size+sizeof(TaskSlot)};
    if(pthread_setspecific(slot_key,slot)){free(slot);return NULL;}
    return slot+1;
}
static void pop_slots(void *ptr,int through){
    pthread_once(&slot_once,init_slots);
    TaskSlot *top=slot_failure?NULL:pthread_getspecific(slot_key),*found=top;
    if(through) while(found && found+1!=ptr) found=found->prev;
    if(!found || found+1!=ptr || pthread_setspecific(slot_key,found->prev)){
        bridge_error=1;
        snprintf(method_error,sizeof method_error,"Invalid Swift task allocation order.");
        return;
    }
    found->prev=NULL;
    drain_slots(top);
}
static void task_deallocate(void *ptr){pop_slots(ptr,0);}
static void task_through(void *ptr){pop_slots(ptr,1);}
static void *current_task(void){return NULL;}
static double reference_epoch(void){return 978307200.0;}
static double reference_now(void){
    struct timespec t;
    if(clock_gettime(CLOCK_REALTIME,&t)) return __builtin_nan("");
    return (double)t.tv_sec-reference_epoch()+t.tv_nsec/1e9;
}
static uintptr_t swift_overlay(const char *path,const char *sym){
    if(!strcmp(path,SWIFT_FOUNDATION)){
        if(!strcmp(sym,"_$s10Foundation4DateV30timeIntervalSinceReferenceDateSdvgZ")) return (uintptr_t)reference_now;
        if(!strcmp(sym,"_$s10Foundation4DateV39timeIntervalBetween1970AndReferenceDateSdvgZ")) return (uintptr_t)reference_epoch;
    } else if(!strcmp(path,SWIFT_CONCURRENCY)){
        if(!strcmp(sym,"_swift_task_alloc")) return (uintptr_t)task_allocate;
        if(!strcmp(sym,"_swift_task_dealloc")) return (uintptr_t)task_deallocate;
        if(!strcmp(sym,"_swift_task_dealloc_through")) return (uintptr_t)task_through;
        if(!strcmp(sym,"_swift_task_getCurrent")) return (uintptr_t)current_task;
    }
    return 0;
}
