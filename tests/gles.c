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
    void (*color)(float,float,float,float)=(void*)gl_symbol("_glClearColor");
    void (*clear)(unsigned)=(void*)gl_symbol("_glClear");
    void (*read_pixel)(int,int,int,int,unsigned,unsigned,void*)=(void*)gl_symbol("_glReadPixels");
    assert(color && clear && read_pixel && !gl_symbol("_glUnlisted") && gl_enter());
    unsigned char rgba[4]={0};
    color(1,0,1,1);
    clear(0x4000);
    read_pixel(0,0,1,1,0x1908,0x1401,rgba);
    assert(rgba[0]==255 && !rgba[1] && rgba[2]==255 && rgba[3]==255);
    gl_leave();
    assert(gl_enter());
    assert(prism_gl()==91);
    gl_leave();
    puts("EGL ES3 pbuffer, color readback and context rebind passed");
}
