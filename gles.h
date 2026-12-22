// SPDX-License-Identifier: MIT
// Offscreen ES 3.0. No UIKit drawable or EAGL object emulation.
#include <dlfcn.h>
#include <time.h>
static void (*egl_timer)(int);
static long long init_ms;
static long long gl_millis(void){
    struct timespec t;
    return clock_gettime(CLOCK_MONOTONIC,&t)?0:(long long)t.tv_sec*1000+t.tv_nsec/1000000;
}
#include "softgl.h"
#include "frames.h"
// Import order is arbitrary. Dispatch common calls only after linking.
static void relay_clear(unsigned m){if(frame_mode) frame_clear(m);else soft_clear(m);}
static void relay_color(float r,float g,float b,float a){
    if(frame_mode) frame_color(r,g,b,a);else soft_color(r,g,b,a);
}
static void relay_view(int x,int y,int w,int h){
    if(frame_mode) frame_view(x,y,w,h);else soft_viewport(x,y,w,h);
}
static unsigned relay_error(void){return frame_mode?frame_error():soft_get();}
static int pixel_only;
static uintptr_t relay_symbol(const char *sym){
    if(!strcmp(sym,"_glClear")) return (uintptr_t)relay_clear;
    if(!strcmp(sym,"_glClearColor")) return (uintptr_t)relay_color;
    if(!strcmp(sym,"_glViewport")) return (uintptr_t)relay_view;
    if(!strcmp(sym,"_glGetError")) return (uintptr_t)relay_error;
    uintptr_t f=frame_symbol(sym);
    if(f){frame_mode=1;return f;}
    f=soft_symbol(sym);
    if(f) pixel_only=1;
    return f;
}
static int cpu_gl,soft_used;
static volatile unsigned char *progress_byte;
static void gl_stage(unsigned char n){if(progress_byte) *progress_byte=n;}
#define GL_PATH "/System/Library/Frameworks/OpenGLES.framework/OpenGLES"
static const char *const gl_names[]={
    "ActiveTexture","AttachShader","BeginQuery","BeginTransformFeedback","BindAttribLocation",
    "BindBuffer","BindBufferBase","BindBufferRange","BindFramebuffer","BindRenderbuffer",
    "BindTexture","BindVertexArray","BlendColor","BlendEquation","BlendEquationSeparate",
    "BlendFunc","BlendFuncSeparate","BlitFramebuffer","BufferData","BufferSubData",
    "CheckFramebufferStatus","Clear","ClearColor","ClearDepthf","ClearStencil","ColorMask",
    "CompileShader","CreateProgram","CreateShader","CullFace","DeleteBuffers","DeleteFramebuffers",
    "DeleteProgram","DeleteQueries","DeleteRenderbuffers","DeleteShader","DeleteTextures",
    "DeleteVertexArrays","DepthFunc","DepthMask","DetachShader","Disable","DisableVertexAttribArray",
    "DrawArrays","DrawArraysInstanced","DrawBuffers","DrawElements","DrawElementsInstanced",
    "Enable","EnableVertexAttribArray","EndQuery","EndTransformFeedback","Finish","Flush",
    "FramebufferRenderbuffer","FramebufferTexture2D","FrontFace","GenBuffers","GenerateMipmap",
    "GenFramebuffers","GenQueries","GenRenderbuffers","GenTextures","GenVertexArrays",
    "GetAttribLocation","GetBooleanv","GetError","GetFloatv","GetIntegerv","GetProgramInfoLog",
    "GetProgramiv","GetQueryObjectuiv","GetShaderInfoLog","GetShaderiv","GetString","GetStringi",
    "GetUniformLocation","IsEnabled","LineWidth","LinkProgram","MapBufferRange","PixelStorei",
    "ReadBuffer","ReadPixels","RenderbufferStorage","Scissor","ShaderSource","StencilFunc",
    "StencilMask","StencilOp","TexImage2D","TexParameterf","TexParameteri","TexStorage2D",
    "TexSubImage2D","Uniform1f","Uniform1i","Uniform2f","Uniform3f","Uniform4f","Uniform4fv",
    "UniformMatrix4fv","UnmapBuffer","UseProgram","VertexAttribPointer","Viewport",NULL
};
static int gl_known(const char *sym){
    if(strncmp(sym,"_gl",3)) return 0;
    for(unsigned i=0;gl_names[i];i++) if(!strcmp(sym+3,gl_names[i])) return 1;
    return 0;
}
static struct {
    void *egl,*gles,*display,*surface,*context;
    void *(*GetDisplay)(void *);
    int (*GetError)(void);
    unsigned (*Initialize)(void *,int *,int *);
    unsigned (*ChooseConfig)(void *,const int *,void **,int,int *);
    void *(*CreatePbufferSurface)(void *,void *,const int *);
    void *(*CreateContext)(void *,void *,void *,const int *);
    unsigned (*MakeCurrent)(void *,void *,void *,void *);
    void *(*GetProcAddress)(const char *);
    int ready,needed;
} gpu;
static int gl_load(void){
    if(gpu.egl) return gpu.ready;
    gl_stage(2);
#ifdef POCKET_MESA
    gpu.egl=dlopen("libEGL.so.1",RTLD_NOW|RTLD_LOCAL);
#else
    gpu.egl=dlopen("libEGL.so",RTLD_NOW|RTLD_LOCAL);
    gpu.gles=dlopen("libGLESv3.so",RTLD_NOW|RTLD_LOCAL);
#endif
    if(!gpu.egl) return 0;
#define LOAD(f) if(!(gpu.f=dlsym(gpu.egl,"egl" #f))) return 0
    LOAD(GetDisplay);
    LOAD(GetError);
    LOAD(Initialize);
    LOAD(ChooseConfig);
    LOAD(CreatePbufferSurface);
    LOAD(CreateContext);
    LOAD(MakeCurrent);
    LOAD(GetProcAddress);
#undef LOAD
    return gpu.ready=1;
}
static uintptr_t gl_symbol(const char *sym){
    if(cpu_gl || pixel_call){
        uintptr_t p=cpu_gl?soft_symbol(sym):relay_symbol(sym);
        if(p) soft_used=1;
        return p;
    }
    if(!gl_known(sym) || !gl_load()) return 0;
    gl_stage(3);
    void *p=gpu.gles?dlsym(gpu.gles,sym+1):NULL;
    if(!p) p=gpu.GetProcAddress(sym+1);
    if(p) gpu.needed=1;
    return (uintptr_t)p;
}
// The isolated worker owns one context. Detach after each Binder transaction
// so another Binder thread can take it for the next action.
static int gl_enter(void){
    if(!gpu.needed) return 1;
    if(!gpu.context){
        void *config=NULL;
        int count=0;
        const int attrs[]={0x3033,1,0x3040,0x40,0x3024,8,0x3023,8,0x3022,8,0x3021,8,0x3038};
        const int surface[]={0x3057,64,0x3056,64,0x3038};
        const int context[]={0x3098,3,0x3038};
        gl_stage(4);
        gpu.display=gpu.GetDisplay(NULL);
        if(!gpu.display) return 0;
        gl_stage(5);
        if(egl_timer) egl_timer(1);
        long long start=gl_millis();
        unsigned ok=gpu.Initialize(gpu.display,NULL,NULL);
        init_ms=gl_millis()-start;
        if(egl_timer) egl_timer(0);
        if(!ok) return 0;
        gl_stage(6);
        if(!gpu.ChooseConfig(gpu.display,attrs,&config,1,&count) || !count) return 0;
        gl_stage(7);
        gpu.surface=gpu.CreatePbufferSurface(gpu.display,config,surface);
        if(!gpu.surface) return 0;
        gl_stage(8);
        gpu.context=gpu.CreateContext(gpu.display,config,NULL,context);
        if(!gpu.context) return 0;
    }
    gl_stage(9);
    return gpu.MakeCurrent(gpu.display,gpu.surface,gpu.surface,gpu.context)!=0;
}
static void gl_leave(void){
    if(gpu.context) gl_stage(11);
    if(gpu.context) gpu.MakeCurrent(gpu.display,NULL,NULL,NULL);
}
