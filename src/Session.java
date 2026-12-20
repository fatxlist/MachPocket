// SPDX-License-Identifier: MIT
package dev.machpocket;

import android.content.*;
import android.os.*;
import android.system.OsConstants;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

// One isolated service per launch. Only the initial transaction carries a program.
final class Session implements ServiceConnection {
    private final Main ui;
    private PackageFile image;
    private byte[] argument;
    private IBinder binder;
    private Thread transfer;
    private boolean bound,pending;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable timeout=()->fail("Истекло время ожидания.");
    Session(Main ui) { this.ui=ui; }

    void open(PackageFile data,byte[] arg) {
        image=data; argument=arg;
        try {
            bound=ui.bindIsolatedService(new Intent(ui,Worker.class),Context.BIND_AUTO_CREATE,
                "job"+UUID.randomUUID().toString().replace("-",""),ui.getMainExecutor(),this);
        } catch(RuntimeException ignored) {}
        if(bound) handler.postDelayed(timeout,8000);
        else ui.result("Android не создал изолированный процесс.");
    }
    void close() {
        handler.removeCallbacks(timeout);
        if(bound) { bound=false; ui.unbindService(this); }
        if(transfer!=null) transfer.interrupt();
        image=null; binder=null;
    }
    private void fail(String msg) {
        if(bound) ui.result(msg);
    }
    @Override public void onServiceDisconnected(ComponentName name) {
        fail("Процесс завершился аварийно или истекли 4 секунды.");
    }
    @Override public void onServiceConnected(ComponentName name,IBinder remote) {
        if(!bound) return;
        binder=remote;
        call(image,argument);
        image=null;
    }
    void tap(int index) {
        if(bound && !pending) call(null,new byte[]{(byte)index});
    }
    private void call(PackageFile data,byte[] arg) {
        IBinder remote=binder;
        pending=true;
        handler.removeCallbacks(timeout);
        boolean disk=data!=null && data.payloadSize()>32*PackageFile.MIB;
        handler.postDelayed(timeout,disk?120000:8000);
        transfer=new Thread(()->{
            Parcel in=Parcel.obtain(),out=Parcel.obtain();
            File tmp=null;
            try {
                if(disk){
                    File dir=ui.getCacheDir();
                    if(dir.getUsableSpace()<data.payloadSize()+128L*PackageFile.MIB)
                        throw new IOException("Недостаточно места для распакованных библиотек.");
                    tmp=File.createTempFile("launch",".tmp",dir);
                    try(FileOutputStream file=new FileOutputStream(tmp)){
                        data.writePayload(file.getChannel());
                    }
                    try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(tmp,ParcelFileDescriptor.MODE_READ_ONLY)){
                        in.writeInt(1);
                        fd.writeToParcel(in,0);
                    }
                } else if(data!=null){
                    try(SharedMemory shm=SharedMemory.create("mach",data.payloadSize())){
                        ByteBuffer buf=shm.mapReadWrite();
                        try {data.writePayload(buf);} finally {SharedMemory.unmap(buf);}
                        if(!shm.setProtect(OsConstants.PROT_READ)) throw new IOException();
                        in.writeInt(0);
                        shm.writeToParcel(in,0);
                    }
                }
                if(data!=null){data.program=null;data.libraries.clear();}
                if(Thread.currentThread().isInterrupted()) return;
                in.writeByteArray(arg);
                if(!remote.transact(data==null?Worker.TAP:Worker.RUN,in,out,0)) throw new IOException();
                out.readException();
                String text=new String(out.createByteArray(),StandardCharsets.UTF_8);
                handler.post(()->{
                    if(!bound) return;
                    pending=false;
                    handler.removeCallbacks(timeout);
                    ui.result(text);
                });
            } catch(Exception e) {
                handler.post(()->fail("Ошибка запуска: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage())));
            } finally { if(tmp!=null) tmp.delete(); in.recycle(); out.recycle(); }
        },"package-transfer");
        transfer.start();
    }
}
