// SPDX-License-Identifier: MIT
package dev.machpocket;
import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.io.IOException;

public final class Worker extends Service {
    private static native boolean restore(byte[] state);
    private static native byte[] changes();
    private native byte[] execute(ByteBuffer program, byte[] argument, boolean fileBacked);
    static final int RUN=IBinder.FIRST_CALL_TRANSACTION, TAP=RUN+1;
    private boolean started;
    private IBinder relay;
    private long commands(int bytes,boolean present){
        Parcel in=Parcel.obtain(),out=Parcel.obtain();
        try {
            in.writeInt(present?1:0);
            in.writeInt(bytes);
            if(!relay.transact(IBinder.FIRST_CALL_TRANSACTION+1,in,out,0)) return 0;
            long result=out.readLong();
            if(result!=0 && present) arm(4000,(byte)1);
            return result;
        } catch(Exception e){return 0;}
        finally {in.recycle();out.recycle();}
    }
    private byte[] pixels(int op,int x,int y,int w,int h,int color){
        Parcel in=Parcel.obtain(),out=Parcel.obtain();
        try {
            in.writeInt(op); in.writeInt(x); in.writeInt(y);
            in.writeInt(w); in.writeInt(h); in.writeInt(color);
            if(!relay.transact(IBinder.FIRST_CALL_TRANSACTION,in,out,0)) return null;
            return out.createByteArray();
        } catch(Exception e){return null;}
        finally {in.recycle();out.recycle();}
    }
    private volatile ByteBuffer stage;
    private static native void configure(int mode,ByteBuffer stage);
    private void terminate() { android.os.Process.killProcess(android.os.Process.myPid()); }

    static final int EGL_MS=15000;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Runnable watchdog;

    // The Binder thread and main looper can race when a timer expires.
    // Ignore a callback already dequeued for a previous phase.
    private synchronized void arm(int ms,byte reason) {
        disarm();
        watchdog=new Runnable(){
            @Override public void run(){
                synchronized(Worker.this){
                    if(watchdog!=this) return;
                    if(stage!=null) stage.put(1,reason);
                    terminate();
                }
            }
        };
        handler.postDelayed(watchdog,ms);
    }
    private synchronized void disarm(){
        if(watchdog!=null) handler.removeCallbacks(watchdog);
        watchdog=null;
    }
    // Called from the native loader only around the first eglInitialize.
    private void initializingEgl(boolean active){
        if(active) arm(EGL_MS,(byte)2);
        else arm(4000,(byte)1);
    }
    @Override public IBinder onBind(Intent intent) {
        return new Binder() {
            @Override protected synchronized boolean onTransact(int code,Parcel in,Parcel out,int flags) throws RemoteException {
                if (code!=RUN && code!=TAP) return super.onTransact(code,in,out,flags);
                if (out==null || started!=(code==TAP)) return false;
                arm(4000,(byte)1);
                ByteBuffer program=null;
                boolean shared=false;
                try {
                    if(code==RUN) {
                        if(in.readInt()==1){
                            try(ParcelFileDescriptor.AutoCloseInputStream input=new ParcelFileDescriptor.AutoCloseInputStream(
                                    ParcelFileDescriptor.CREATOR.createFromParcel(in))){
                                FileChannel channel=input.getChannel();
                                long size=channel.size();
                                if(size<32 || size>PackageFile.MAX_PAYLOAD) return false;
                                program=channel.map(FileChannel.MapMode.READ_ONLY,0,size);
                            } catch(IOException e){return false;}
                        } else {
                            try(SharedMemory shm=SharedMemory.CREATOR.createFromParcel(in)) {
                                if(shm.getSize()<32 || shm.getSize()>PackageFile.MAX_PAYLOAD) return false;
                                program=shm.mapReadOnly();
                                shared=true;
                            } catch(android.system.ErrnoException e){return false;}
                        }
                        int mode=in.readInt();
                        if(mode==2) relay=in.readStrongBinder();
                        try(SharedMemory trace=SharedMemory.CREATOR.createFromParcel(in)){
                            if(trace.getSize()<(mode==2?PixelRelay.TRACE_SIZE:2)) return false;
                            stage=trace.mapReadWrite();
                        } catch(android.system.ErrnoException e){return false;}
                        System.loadLibrary("pocket");
                        configure(mode,stage);
                        if(!restore(in.createByteArray())) throw new IllegalStateException("Invalid guest storage.");
                        started=true;
                    }
                    byte[] arg=in.createByteArray();
                    if(arg==null || (code==RUN?arg.length>256:arg.length<1 || arg.length>4113)) return false;
                    byte[] result=execute(program,arg,program!=null && !shared);
                    out.writeNoException();
                    out.writeByteArray(result);
                    out.writeByteArray(changes());
                    return true;
                } finally { if(shared) SharedMemory.unmap(program); disarm(); }
            }
        };
    }

    @Override public void onDestroy() { super.onDestroy(); terminate(); }
}
