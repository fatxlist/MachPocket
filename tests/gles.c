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
int main(void){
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
    assert(color && clear && read_pixel && !gl_symbol("_glUnlisted") && gl_enter());
    assert(step==9);
    unsigned char rgba[4]={0};
    color(1,0,1,1);
    clear(0x4000);
    read_pixel(0,0,1,1,0x1908,0x1401,rgba);
    assert(rgba[0]==255 && !rgba[1] && rgba[2]==255 && rgba[3]==255);
    gl_leave();
    assert(gl_enter());
    assert(prism_gl()==91);
    gl_leave();
    assert(step==11);
    puts("CPU RGBA8, EGL ES3 pbuffer, color readback and context rebind passed");
}
