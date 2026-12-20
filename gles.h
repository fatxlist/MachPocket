// SPDX-License-Identifier: MIT
// Offscreen ES 3.0. No UIKit drawable or EAGL object emulation.
#include <dlfcn.h>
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
#ifdef POCKET_MESA
    gpu.egl=dlopen("libEGL.so.1",RTLD_NOW|RTLD_LOCAL);
#else
    gpu.egl=dlopen("libEGL.so",RTLD_NOW|RTLD_LOCAL);
    gpu.gles=dlopen("libGLESv3.so",RTLD_NOW|RTLD_LOCAL);
#endif
    if(!gpu.egl) return 0;
#define LOAD(f) if(!(gpu.f=dlsym(gpu.egl,"egl" #f))) return 0
    LOAD(GetDisplay);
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
    if(!gl_known(sym) || !gl_load()) return 0;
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
        gpu.display=gpu.GetDisplay(NULL);
        if(!gpu.display || !gpu.Initialize(gpu.display,NULL,NULL) ||
           !gpu.ChooseConfig(gpu.display,attrs,&config,1,&count) || !count) return 0;
        gpu.surface=gpu.CreatePbufferSurface(gpu.display,config,surface);
        if(!gpu.surface) return 0;
        gpu.context=gpu.CreateContext(gpu.display,config,NULL,context);
        if(!gpu.context) return 0;
    }
    return gpu.MakeCurrent(gpu.display,gpu.surface,gpu.surface,gpu.context)!=0;
}
static void gl_leave(void){
    if(gpu.context) gpu.MakeCurrent(gpu.display,NULL,NULL,NULL);
}
