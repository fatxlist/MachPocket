// SPDX-License-Identifier: MIT
package dev.machpocket;
import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Worker extends Service {
    private static native byte[] execute(byte[] program, byte[] argument);
    private final AtomicBoolean started=new AtomicBoolean();
    private void terminate() { android.os.Process.killProcess(android.os.Process.myPid()); }

    @Override public IBinder onBind(Intent intent) {
        return new Binder() {
            @Override protected boolean onTransact(int code,Parcel in,Parcel out,int flags) throws RemoteException {
                if (code!=FIRST_CALL_TRANSACTION) return super.onTransact(code,in,out,flags);
                if (out==null || !started.compareAndSet(false,true)) return false;
                byte[] program=in.createByteArray(), arg=in.createByteArray();
                if (program==null || arg==null || program.length>PackageFile.MAX || arg.length>256) return false;
                new Handler(Looper.getMainLooper()).postDelayed(Worker.this::terminate,4000);
                System.loadLibrary("pocket");
                byte[] result=execute(program,arg);
                out.writeNoException();
                out.writeByteArray(result);
                return true;
            }
        };
    }

    @Override public void onDestroy() { super.onDestroy(); terminate(); }
}
