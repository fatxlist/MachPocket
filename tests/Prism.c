// SPDX-License-Identifier: MIT
// ARM64 iOS ABI probes. No Apple SDK or runtime is linked into this sample.
#ifdef GPU
#ifndef POCKET_MESA
extern void glClearColor(float,float,float,float),glClear(unsigned);
extern void glViewport(int,int,int,int),glEnable(unsigned),glScissor(int,int,int,int);
extern void glReadPixels(int,int,int,int,unsigned,unsigned,void *);
extern unsigned glGetError(void);
#endif
int main(void){
    glViewport(0,0,64,64);
    glClearColor(0,0,1,1);
    glClear(0x4000);
    glEnable(0x0c11);
    glScissor(0,0,1,1);
    glClearColor(1,0,0,1);
    glClear(0x4000);
    unsigned char pixels[8]={0};
    glReadPixels(0,0,2,1,0x1908,0x1401,pixels);
    if(glGetError()) return 1;
    if(pixels[0]!=255 || pixels[1] || pixels[2] || pixels[3]!=255 ||
       pixels[4] || pixels[5] || pixels[6]!=255 || pixels[7]!=255) return 2;
    return 91;
}
#else
typedef unsigned long Size;
typedef struct {long value;int scale;unsigned flags;long epoch;} Time;
extern Time CMTimeMake(long,int),CMTimeMakeWithEpoch(long,int,long);
extern double CMTimeGetSeconds(Time);
extern int CMTimeCompare(Time,Time);
extern const Time kCMTimeZero;
extern int CMBlockBufferCreateWithMemoryBlock(void*,void*,Size,void*,void*,Size,Size,unsigned,void**);
extern int CMBlockBufferCopyDataBytes(void*,Size,Size,void*);
extern int CMBlockBufferReplaceDataBytes(const void*,void*,Size,Size);
extern int CMBlockBufferGetDataPointer(void*,Size,Size*,Size*,char**);
extern Size CMBlockBufferGetDataLength(void*);
#define SWIFT __attribute__((swiftcall))
extern SWIFT void *swift_task_alloc(Size);
extern SWIFT void swift_task_dealloc(void*),swift_task_dealloc_through(void*);
extern SWIFT void *swift_task_getCurrent(void);
extern SWIFT double date_now(void) __asm__("_$s10Foundation4DateV30timeIntervalSinceReferenceDateSdvgZ");
extern SWIFT double epoch(void) __asm__("_$s10Foundation4DateV39timeIntervalBetween1970AndReferenceDateSdvgZ");
extern double CFAbsoluteTimeGetCurrent(void);
extern int puts(const char *);
int main(void){
    Time a=CMTimeMake(3,2),b=CMTimeMake(90,60);
    if(CMTimeGetSeconds(a)!=1.5 || CMTimeCompare(a,b) || CMTimeCompare(b,kCMTimeZero)!=1 ||
       CMTimeCompare(CMTimeMakeWithEpoch(0,1,1),b)!=1) return 1;
    void *block=0;
    if(CMBlockBufferCreateWithMemoryBlock(0,0,32,0,0,4,12,0,&block) ||
       CMBlockBufferGetDataLength(block)!=12 || CMBlockBufferReplaceDataBytes("Prism",block,3,6)) return 2;
    char *ptr=0,out[6];
    Size rest=0,total=0;
    if(CMBlockBufferGetDataPointer(block,3,&rest,&total,&ptr) || rest!=9 || total!=12 ||
       !ptr || ptr[0]!='P' || CMBlockBufferCopyDataBytes(block,3,6,out) || out[4]!='m' ||
       !CMBlockBufferCopyDataBytes(block,11,6,out)) return 3;
    if(swift_task_getCurrent()) return 4;
    volatile char *one=swift_task_alloc(64);
    void *two=swift_task_alloc(17);
    if(!one || !two || ((Size)two&15)) return 5;
    *one=9;
    swift_task_dealloc(two);
    if(*one!=9 || !swift_task_alloc(1)) return 6;
    swift_task_dealloc_through((void*)one);
    double t=date_now(),delta=CFAbsoluteTimeGetCurrent()-t;
    if(epoch()!=978307200.0 || t<=0 || delta<0 || delta>2) return 7;
    puts(out);
    return 90;
}
#endif
