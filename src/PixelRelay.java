// SPDX-License-Identifier: MIT
package dev.machpocket;

import android.opengl.*;
import android.os.*;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import static android.opengl.EGL14.*;
import static android.opengl.GLES20.*;

// Per-session endpoint. The worker can only initialize a fixed pbuffer,
// clear a bounded rectangle, or read its own pixels. No guest pointers or code.
final class PixelRelay extends Binder {
    private final ExecutorService thread=Executors.newSingleThreadExecutor();
    private EGLDisplay display=EGL_NO_DISPLAY;
    private EGLContext context=EGL_NO_CONTEXT;
    private EGLSurface surface=EGL_NO_SURFACE;
    private boolean ready,attempted;
    private int calls;
    volatile String status="waiting";
    private static final int SIZE=64;

    @Override protected synchronized boolean onTransact(int code,Parcel in,Parcel out,int flags){
        if(code!=FIRST_CALL_TRANSACTION || out==null || in.dataSize()!=24 ||
           thread.isShutdown() || ++calls>4096) return false;
        int op=in.readInt(),x=in.readInt(),y=in.readInt(),w=in.readInt(),h=in.readInt(),color=in.readInt();
        if(op<0 || op>2 || x<0 || y<0 || w<0 || h<0 || w>SIZE-x || h>SIZE-y) return false;
        try {
            byte[] result=thread.submit(()->command(op,x,y,w,h,color)).get(13,TimeUnit.SECONDS);
            if(result==null) return false;
            out.writeByteArray(result);
            return true;
        } catch(Exception e){
            status+=" · "+e.getClass().getSimpleName();
            return false;
        }
    }
    private byte[] command(int op,int x,int y,int w,int h,int color){
        if(op==0){
            if(attempted) return null;
            attempted=true;
            ready=init();
            if(!ready) status+=" · EGL 0x"+Integer.toHexString(eglGetError());
            return ready?new byte[0]:null;
        }
        if(!ready) return null;
        byte[] result=new byte[0];
        if(op==1){
            glEnable(GL_SCISSOR_TEST);
            glScissor(x,y,w,h);
            glClearColor((color&255)/255f,((color>>>8)&255)/255f,((color>>>16)&255)/255f,(color>>>24)/255f);
            glClear(GL_COLOR_BUFFER_BIT);
        } else {
            if(w==0 || h==0) return null;
            result=new byte[w*h*4];
            ByteBuffer pixels=ByteBuffer.allocateDirect(result.length);
            glReadPixels(x,y,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
            pixels.position(0);
            pixels.get(result);
        }
        int error=glGetError();
        if(error!=GL_NO_ERROR){status="GL error 0x"+Integer.toHexString(error);return null;}
        return result;
    }
    private boolean init(){
        status="eglGetDisplay";
        display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if(display==EGL_NO_DISPLAY) return false;
        status="eglInitialize";
        if(!eglInitialize(display,new int[2],0,new int[2],0)) return false;
        status="eglChooseConfig";
        int[] attr={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,0x40,
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
        EGLConfig[] config=new EGLConfig[1];
        int[] count=new int[1];
        if(!eglChooseConfig(display,attr,0,config,0,1,count,0) || count[0]==0) return false;
        status="eglCreateContext";
        context=eglCreateContext(display,config[0],EGL_NO_CONTEXT,new int[]{EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE},0);
        if(context==EGL_NO_CONTEXT) return false;
        status="eglCreatePbufferSurface";
        surface=eglCreatePbufferSurface(display,config[0],new int[]{EGL_WIDTH,SIZE,EGL_HEIGHT,SIZE,EGL_NONE},0);
        if(surface==EGL_NO_SURFACE) return false;
        status="eglMakeCurrent";
        if(!eglMakeCurrent(display,surface,surface,context)) return false;
        status=glGetString(GL_RENDERER)+" · "+glGetString(GL_VERSION);
        return true;
    }
    void close(){
        // Never block the UI thread on a driver call.
        thread.execute(()->{
            if(display==EGL_NO_DISPLAY) return;
            eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
            if(surface!=EGL_NO_SURFACE) eglDestroySurface(display,surface);
            if(context!=EGL_NO_CONTEXT) eglDestroyContext(display,context);
            eglTerminate(display);
            eglReleaseThread();
        });
        thread.shutdown();
    }
}
