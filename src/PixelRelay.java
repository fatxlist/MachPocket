// SPDX-License-Identifier: MIT
package dev.machpocket;

import android.opengl.*;
import android.os.*;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import static android.opengl.EGL14.*;
import static android.opengl.GLES20.*;

import android.graphics.SurfaceTexture;
import android.view.Surface;
import android.view.Choreographer;
import java.util.Locale;

// Per-session endpoint. Pixel and window commands use separate surfaces.
final class PixelRelay extends Binder {
    private final ExecutorService thread=Executors.newSingleThreadExecutor();
    private EGLDisplay display=EGL_NO_DISPLAY;
    private EGLContext context=EGL_NO_CONTEXT;
    private EGLSurface surface=EGL_NO_SURFACE;
    private boolean ready,attempted;
    private final Main ui;
    private final CompletableFuture<SurfaceTexture> texture=new CompletableFuture<>();
    private final FrameStream stream=new FrameStream();
    private Surface window;
    private int width,height;
    private final FrameClock clock=new FrameClock();
    private final Choreographer vsync=Choreographer.getInstance();
    static final int TRACE_SIZE=16+98304;
    private ByteBuffer slot;
    private final byte[] snapshot=new byte[98304];
    private long sharedBytes;
    private volatile long input=1;
    private volatile int pairEvents;
    void attach(ByteBuffer mapping,PackageFile app){
        slot=mapping;
        stream.textureSource=new BundleImages(app);
    }
    private volatile int touches,updates;
    private volatile float hz;
    void touched(int x,int y,int x2,int y2,int count){
        if((input&STOP)!=0) return;
        long value=1L|(count>0?2:0)|(x<<2)|(y<<12);
        if(count==2){
            value|=(1L<<23)|((long)x2<<24)|((long)y2<<34);
            pairEvents++;
        }
        input=value;
        touches++;
    }
    void updated(){updates++;}
    private static final int STOP=1<<22;
    void requestStop(){input|=STOP;}
    // Only the single EGL thread waits for a tick. Reuse its callback and
    // avoid boxing frame timestamps or allocating futures at display rate.
    private final Object tickLock=new Object();
    private long tickTime;
    private boolean waiting;
    private final Choreographer.FrameCallback callback=this::frame;
    private void frame(long time){
        android.view.Display d=ui.getWindow().getDecorView().getDisplay();
        hz=d==null?0:d.getRefreshRate();
        synchronized(tickLock){
            tickTime=time;
            waiting=false;
            tickLock.notifyAll();
        }
    }
    private long nextTick() throws Exception {
        long deadline=SystemClock.uptimeMillis()+2000;
        synchronized(tickLock){
            waiting=true;
            vsync.postFrameCallback(callback);
            while(waiting){
                long remaining=deadline-SystemClock.uptimeMillis();
                if(remaining<=0) throw new TimeoutException("Display tick timed out");
                tickLock.wait(remaining);
            }
            return tickTime;
        }
    }
    private volatile String stats="";
    PixelRelay(Main ui){this.ui=ui;}
    void available(SurfaceTexture t){if(t!=null) texture.complete(t);}
    String summary(){
        String detail;
        synchronized(clock){
            if(clock.frames>0) publishTiming();
            detail=clock.diagnostics();
        }
        String snapshot=stats;
        return snapshot.isEmpty()?"":snapshot+detail+"\nTexture updates: "+updates+" · pointer events: "+touches+
            " · two-finger events: "+pairEvents+"\nShared commands: "+sharedBytes+" B · bundle textures: "+stream.images;
    }
    private int calls;
    private volatile boolean failed;
    // onTransact serializes callers. Exactly one task may be outstanding,
    // and a timeout permanently fails this relay before it can be reused.
    private final Semaphore done=new Semaphore(0);
    private int batchBytes;
    private long submitted;
    private boolean batchPresent,batchOk;
    private Exception batchError;
    private final Runnable batch=()->{
        try {batchOk=draw(batchBytes,batchPresent);}
        catch(Exception ex){batchError=ex;}
        finally {done.release();}
    };
    private boolean draw(int bytes,boolean present) throws Exception {
        long started=System.nanoTime();
        if(!ready || window==null || failed) return false;
        // Guest memory is mutable. Decode only a private, bounded snapshot.
        slot.position(16);
        slot.get(snapshot,0,bytes);
        stream.run(snapshot,bytes,width,height);
        sharedBytes+=bytes;
        if(!present) return true;
        long readyAt=System.nanoTime();
        long tick=nextTick();
        long awake=System.nanoTime();
        if(!eglSwapBuffers(display,surface))
            throw new IllegalStateException("eglSwapBuffers 0x"+Integer.toHexString(eglGetError()));
        long swapped=System.nanoTime();
        synchronized(clock){clock.sample(submitted,started,readyAt,tick,awake,swapped,hz);}
        if(clock.frames==1 || clock.frames%24==0) publishTiming();
        return true;
    }
    private void publishTiming(){
        String timing=String.format(Locale.US,"%d frames · %.2f ms · ~%d missed ticks",
                clock.frames,clock.tickMs(),clock.missed);
        stats="\n"+timing+String.format(Locale.US,
                "\nDisplay %.1f Hz · %.1f swaps/s · max tick gap %.2f ms\n%d commands · %d batches",
                hz,clock.swapsPerSecond(),clock.worst/1e6,stream.commands,stream.batches);
        ui.runOnUiThread(()->ui.timing(this,timing));
    }
    volatile String status="waiting";
    private static final int SIZE=64;

    @Override protected synchronized boolean onTransact(int code,Parcel in,Parcel out,int flags){
        if(out==null || failed || thread.isShutdown() || ++calls>4096) return false;
        if(code==FIRST_CALL_TRANSACTION+1){
            if(in.dataSize()!=8) return false;
            boolean present=in.readInt()!=0;
            int bytes=in.readInt();
            if(bytes<0 || bytes%4!=0 || bytes>snapshot.length) return false;
            try {
                batchBytes=bytes;
                batchPresent=present;
                batchOk=false;
                submitted=System.nanoTime();
                thread.execute(batch);
                if(!done.tryAcquire(3,TimeUnit.SECONDS)) throw new TimeoutException("Frame timeout");
                if(batchError!=null) throw batchError;
                boolean ok=batchOk;
                if(ok && present) calls=0;
                long aspect=Math.min(65535,Math.round(4096f*width/Math.max(1,height)));
                out.writeLong(ok?(input|(aspect<<44)):0);
                return true;
            } catch(Exception e){
                failed=true;
                String reason=String.valueOf(e.getCause()==null?e:e.getCause());
                status+=" · "+reason.substring(0,Math.min(400,reason.length()));
                return false;
            }
        }
        if(code!=FIRST_CALL_TRANSACTION || in.dataSize()!=24) return false;
        int op=in.readInt(),x=in.readInt(),y=in.readInt(),w=in.readInt(),h=in.readInt(),color=in.readInt();
        if(op<0 || op>3 || x<0 || y<0 || w<0 || h<0 || w>SIZE-x || h>SIZE-y) return false;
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
        if(op==0 || op==3){
            if(attempted) return null;
            attempted=true;
            ready=init(op==3);
            if(!ready) status+=" · EGL 0x"+Integer.toHexString(eglGetError());
            return ready?new byte[0]:null;
        }
        if(!ready || window!=null) return null;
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
    private boolean init(boolean onscreen){
        status="eglGetDisplay";
        display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if(display==EGL_NO_DISPLAY) return false;
        status="eglInitialize";
        if(!eglInitialize(display,new int[2],0,new int[2],0)) return false;
        status="eglChooseConfig";
        int[] attr={EGL_SURFACE_TYPE,onscreen?EGL_WINDOW_BIT:EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,0x40,
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
        EGLConfig[] config=new EGLConfig[1];
        int[] count=new int[1];
        if(!eglChooseConfig(display,attr,0,config,0,1,count,0) || count[0]==0) return false;
        status="eglCreateContext";
        context=eglCreateContext(display,config[0],EGL_NO_CONTEXT,new int[]{EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE},0);
        if(context==EGL_NO_CONTEXT) return false;
        if(onscreen){
            status="TextureView";
            ui.runOnUiThread(()->ui.prepareScreen(this));
            try {window=new Surface(texture.get(3,TimeUnit.SECONDS));}
            catch(Exception e){return false;}
            status="eglCreateWindowSurface";
            surface=eglCreateWindowSurface(display,config[0],window,new int[]{EGL_NONE},0);
        } else {
            status="eglCreatePbufferSurface";
            surface=eglCreatePbufferSurface(display,config[0],new int[]{EGL_WIDTH,SIZE,EGL_HEIGHT,SIZE,EGL_NONE},0);
        }
        if(surface==EGL_NO_SURFACE) return false;
        status="eglMakeCurrent";
        if(!eglMakeCurrent(display,surface,surface,context)) return false;
        if(onscreen){
            int[] size=new int[2];
            if(!eglQuerySurface(display,surface,EGL_WIDTH,size,0) ||
               !eglQuerySurface(display,surface,EGL_HEIGHT,size,1)) return false;
            width=size[0];height=size[1];
            eglSwapInterval(display,1);
        }
        status=glGetString(GL_RENDERER)+" · "+glGetString(GL_VERSION);
        return true;
    }
    void close(){
        texture.cancel(false);
        // Never block the UI thread on a driver call.
        thread.execute(()->{
            if(slot!=null){SharedMemory.unmap(slot);slot=null;}
            if(display==EGL_NO_DISPLAY) return;
            eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
            if(surface!=EGL_NO_SURFACE) eglDestroySurface(display,surface);
            if(context!=EGL_NO_CONTEXT) eglDestroyContext(display,context);
            if(window!=null) window.release();
            eglTerminate(display);
            eglReleaseThread();
        });
        thread.shutdown();
    }
}
