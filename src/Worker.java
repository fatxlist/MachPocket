// SPDX-License-Identifier: MIT
package dev.machpocket;
import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.io.IOException;

public final class Worker extends Service {
    private static native byte[] execute(ByteBuffer program, byte[] argument, boolean fileBacked);
    static final int RUN=IBinder.FIRST_CALL_TRANSACTION, TAP=RUN+1;
    private boolean started;
    private volatile ByteBuffer stage;
    private static native void configure(boolean cpu,ByteBuffer stage);
    private void terminate() { android.os.Process.killProcess(android.os.Process.myPid()); }

    @Override public IBinder onBind(Intent intent) {
        Handler handler=new Handler(Looper.getMainLooper());
        Runnable watchdog=()->{
            ByteBuffer trace=stage;
            if(trace!=null) trace.put(1,(byte)1);
            terminate();
        };
        return new Binder() {
            @Override protected synchronized boolean onTransact(int code,Parcel in,Parcel out,int flags) throws RemoteException {
                if (code!=RUN && code!=TAP) return super.onTransact(code,in,out,flags);
                if (out==null || started!=(code==TAP)) return false;
                handler.postDelayed(watchdog,4000);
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
                        boolean cpu=in.readInt()!=0;
                        try(SharedMemory trace=SharedMemory.CREATOR.createFromParcel(in)){
                            if(trace.getSize()<2) return false;
                            stage=trace.mapReadWrite();
                        } catch(android.system.ErrnoException e){return false;}
                        System.loadLibrary("pocket");
                        configure(cpu,stage);
                        started=true;
                    }
                    byte[] arg=in.createByteArray();
                    if(arg==null || arg.length>256 || (code==TAP && arg.length!=1)) return false;
                    byte[] result=execute(program,arg,program!=null && !shared);
                    out.writeNoException();
                    out.writeByteArray(result);
                    return true;
                } finally { if(shared) SharedMemory.unmap(program); handler.removeCallbacks(watchdog); }
            }
        };
    }

    @Override public void onDestroy() { super.onDestroy(); terminate(); }
}
