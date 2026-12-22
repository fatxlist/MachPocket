// SPDX-License-Identifier: MIT
#include <stdint.h>
#include <string.h>
#include <assert.h>
#include <stdio.h>
#define POCKET_MESA
#include "../gles.h"
#define GPU
#define main prism_gl
#define glViewport ((void(*)(int,int,int,int))gl_symbol("_glViewport"))
#define glClearColor ((void(*)(float,float,float,float))gl_symbol("_glClearColor"))
#define glClear ((void(*)(unsigned))gl_symbol("_glClear"))
#define glEnable ((void(*)(unsigned))gl_symbol("_glEnable"))
#define glScissor ((void(*)(int,int,int,int))gl_symbol("_glScissor"))
#define glReadPixels ((void(*)(int,int,int,int,unsigned,unsigned,void*))gl_symbol("_glReadPixels"))
#define glGetError ((unsigned(*)(void))gl_symbol("_glGetError"))
#include "Prism.c"
#undef main
static int transitions;
static void check_timer(int active){
    assert(*progress_byte==5 && active==!(transitions%2));
    transitions++;
}
static unsigned (*real_init)(void*,int*,int*);
static unsigned delayed_init(void *display,int *major,int *minor){
    assert(transitions==3);
    struct timespec delay={4,100000000};
    while(nanosleep(&delay,&delay)!=0){}
    return real_init(display,major,minor);
}
static unsigned failed_init(void *display,int *major,int *minor){
    assert(transitions==1);
    return 0;
}
static int mesa_pixels(int op,int x,int y,int w,int h,uint32_t color,void *dst){
    assert(x>=0 && y>=0 && w<=64-x && h<=64-y);
    // Resolve against the live Mesa context while the guest uses the relay.
    pixel_call=NULL;
    if(op==1){
        glEnable(0xc11);
        glScissor(x,y,w,h);
        glClearColor((color&255)/255.f,((color>>8)&255)/255.f,
                     ((color>>16)&255)/255.f,(color>>24)/255.f);
        glClear(0x4000);
    } else {
        assert(op==2);
        glReadPixels(x,y,w,h,0x1908,0x1401,dst);
    }
    int ok=!glGetError();
    pixel_call=mesa_pixels;
    return ok;
}
static int check_asset(const void *src,int bytes,int present){
    const uint32_t *words=src;
    assert(!present && bytes==24 && words[0]==26 && words[1]==0 && words[2]==11);
    assert(!memcmp(words+3,"Balloon.png",12));
    return 1;
}
int main(void){
    frame_call=check_asset;
    bundle_texture("");
    assert(soft_get()==0x501 && !queued);
    bundle_texture("Balloon.png");
    assert(queued==6 && submit_frame(0) && !queued);
    frame_call=NULL;
    unsigned char step=0;
    progress_byte=&step;
    cpu_gl=1;
    assert(prism_gl()==91 && !gpu.egl && !gpu.needed && soft_used);
    assert(!gl_symbol("_glDrawArrays"));
    unsigned char sample[4]={1,2,3,4};
    soft_read(63,0,2,1,0x1908,0x1401,sample);
    assert(soft_get()==0x501 && sample[0]==1 && !soft_get());
    soft_scissor(-1,-1,2,2);
    soft_color(-2,0.5f,3,1);
    soft_clear(0x4000);
    soft_read(0,0,1,1,0x1908,0x1401,sample);
    assert(!sample[0] && sample[1]==128 && sample[2]==255 && sample[3]==255);
    soft_disable(0xc11);
    soft_clear(0x4000);
    soft_read(63,63,1,1,0x1908,0x1401,sample);
    assert(sample[1]==128 && !soft_get());
    cpu_gl=0;
    void (*color)(float,float,float,float)=(void*)gl_symbol("_glClearColor");
    void (*clear)(unsigned)=(void*)gl_symbol("_glClear");
    void (*read_pixel)(int,int,int,int,unsigned,unsigned,void*)=(void*)gl_symbol("_glReadPixels");
    assert(color && clear && read_pixel && !gl_symbol("_glUnlisted"));
    egl_timer=check_timer;
    real_init=gpu.Initialize;
    gpu.Initialize=failed_init;
    assert(!gl_enter() && transitions==2 && step==5);
    gpu.Initialize=delayed_init;
    assert(gl_enter() && transitions==4 && init_ms>=4000);
    assert(step==9);
    unsigned char rgba[4]={0};
    color(1,0,1,1);
    clear(0x4000);
    read_pixel(0,0,1,1,0x1908,0x1401,rgba);
    assert(rgba[0]==255 && !rgba[1] && rgba[2]==255 && rgba[3]==255);
    gl_leave();
    assert(gl_enter());
    assert(prism_gl()==91);
    pixel_call=mesa_pixels;
    assert(prism_gl()==91);
    soft_scissor(-10,-10,11,11);
    soft_color(0,1,0,1);
    soft_clear(0x4000);
    soft_read(0,0,1,1,0x1908,0x1401,sample);
    assert(!soft_get() && sample[1]==255 && sample[0]==0);
    pixel_call=NULL;
    gl_leave();
    assert(step==11 && transitions==4);
    puts("CPU RGBA8, EGL ES3 pbuffer, color readback and context rebind passed");
}
