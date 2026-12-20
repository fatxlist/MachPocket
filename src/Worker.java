// SPDX-License-Identifier: MIT
package dev.machpocket;
import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.nio.ByteBuffer;

public final class Worker extends Service {
    private static native byte[] execute(byte[] program, byte[] argument);
    static final int RUN=IBinder.FIRST_CALL_TRANSACTION, TAP=RUN+1;
    private boolean started;
    private void terminate() { android.os.Process.killProcess(android.os.Process.myPid()); }

    @Override public IBinder onBind(Intent intent) {
        Handler handler=new Handler(Looper.getMainLooper());
        Runnable watchdog=this::terminate;
        return new Binder() {
            @Override protected synchronized boolean onTransact(int code,Parcel in,Parcel out,int flags) throws RemoteException {
                if (code!=RUN && code!=TAP) return super.onTransact(code,in,out,flags);
                if (out==null || started!=(code==TAP)) return false;
                handler.postDelayed(watchdog,4000);
                try {
                    byte[] program;
                    if(code==RUN) {
                        try(SharedMemory shm=SharedMemory.CREATOR.createFromParcel(in)) {
                            if(shm.getSize()<32 || shm.getSize()>PackageFile.MAX+4*1024*1024+12) return false;
                            program=new byte[shm.getSize()];
                            ByteBuffer buf=shm.mapReadOnly();
                            try { buf.get(program); } finally { SharedMemory.unmap(buf); }
                        } catch(android.system.ErrnoException e){ return false; }
                        System.loadLibrary("pocket");
                        started=true;
                    } else program=new byte[1];
                    byte[] arg=in.createByteArray();
                    if(arg==null || arg.length>256 || (code==TAP && arg.length!=1)) return false;
                    byte[] result=execute(program,arg);
                    out.writeNoException();
                    out.writeByteArray(result);
                    return true;
                } finally { handler.removeCallbacks(watchdog); }
            }
        };
    }

    @Override public void onDestroy() { super.onDestroy(); terminate(); }
}
