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
    private final Runnable timeout=()->fail("Timed out.");
    private final boolean cpu;
    private SharedMemory trace;
    private ByteBuffer stage;
    private static final String[] STEPS={"worker setup","Mach-O load","load EGL libraries","resolve GL",
        "eglGetDisplay","eglInitialize","eglChooseConfig","eglCreatePbufferSurface","eglCreateContext",
        "eglMakeCurrent","guest code","EGL detach","Android EGL relay"};
    private final PixelRelay relay;
    Session(Main ui,boolean cpu,boolean useRelay) {
        this.ui=ui; this.cpu=cpu;
        relay=useRelay?new PixelRelay(ui):null;
    }
    boolean owns(PixelRelay r){return relay==r;}
    private boolean stopping;
    void heartbeat(){
        if(!bound || !pending || stopping) return;
        handler.removeCallbacks(timeout);
        handler.postDelayed(timeout,8000);
    }
    void stopFrames(){
        if(!bound || relay==null || stopping) return;
        stopping=true;
        relay.requestStop();
        handler.postDelayed(()->{
            if(bound) ui.result("Stopped by user."+relayInfo());
        },500);
    }
    private String relayInfo(){
        return relay==null?"":"\nAndroid EGL relay: "+relay.status+relay.summary();
    }
    private String diagnostic(String message){
        if(stage==null) return message;
        int n=stage.get(0)&255;
        if(stage.get(1)==1) message="Worker watchdog reached 4 seconds.";
        if(stage.get(1)==2) message="EGL initialization timed out after "+Worker.EGL_MS/1000+" seconds.";
        return message+relayInfo()+"\nLast stage: "+(n<STEPS.length?STEPS[n]:"unknown");
    }

    void open(PackageFile data,byte[] arg) {
        image=data; argument=arg;
        try {
            trace=SharedMemory.create("progress",relay==null?2:PixelRelay.TRACE_SIZE);
            if(relay!=null) relay.attach(trace.mapReadOnly(),data);
            stage=trace.mapReadOnly();
            bound=ui.bindIsolatedService(new Intent(ui,Worker.class),Context.BIND_AUTO_CREATE,
                "job"+UUID.randomUUID().toString().replace("-",""),ui.getMainExecutor(),this);
        } catch(RuntimeException | android.system.ErrnoException ignored) {}
        if(bound) handler.postDelayed(timeout,8000);
        else ui.result("Android failed to create an isolated process.");
    }
    void close() {
        handler.removeCallbacks(timeout);
        if(bound) { bound=false; ui.unbindService(this); }
        if(transfer!=null) transfer.interrupt();
        if(stage!=null){SharedMemory.unmap(stage);stage=null;}
        if(trace!=null){trace.close();trace=null;}
        if(relay!=null) relay.close();
        image=null; binder=null;
    }
    private void fail(String msg) {
        if(bound) ui.result(diagnostic(msg));
    }
    @Override public void onServiceDisconnected(ComponentName name) {
        fail("Worker disconnected.");
    }
    @Override public void onServiceConnected(ComponentName name,IBinder remote) {
        if(!bound) return;
        binder=remote;
        call(image,argument);
        image=null;
    }
    private android.util.AtomicFile store;
    private static final int STORE_SIZE=10752;
    private void prepareStore(byte[] digest){
        String id=android.util.Base64.encodeToString(digest,android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP);
        store=new android.util.AtomicFile(new File(ui.getNoBackupFilesDir(),"guest-v1-"+id));
    }
    private byte[] restore() throws IOException {
        if(!store.getBaseFile().exists()) return null;
        try(DataInputStream input=new DataInputStream(store.openRead())){
            byte[] state=new byte[STORE_SIZE];
            input.readFully(state);
            if(input.read()!=-1) throw new IOException("Invalid guest storage size.");
            return state;
        }
    }
    private void commit(byte[] state) throws IOException {
        if(state==null) return;
        if(state.length!=STORE_SIZE) throw new IOException("Invalid guest update.");
        FileOutputStream file=store.startWrite();
        try {file.write(state); store.finishWrite(file);}
        catch(IOException e){store.failWrite(file);throw e;}
    }
    private final java.util.ArrayDeque<Integer> events=new java.util.ArrayDeque<>();
    private int desired=251;
    void lifecycle(int event){
        if(!bound || desired==252 || desired==event) return;
        desired=event;
        events.add(event);
        dispatch();
    }
    private void dispatch(){
        if(bound && !pending && binder!=null && !events.isEmpty()){
            call(null,new byte[]{events.remove().byteValue()});
        }
    }
    void tap(int index) {
        if(bound && !pending) call(null,new byte[]{(byte)index});
    }
    private void call(PackageFile data,byte[] arg) {
        IBinder remote=binder;
        SharedMemory progress=trace;
        pending=true;
        handler.removeCallbacks(timeout);
        boolean disk=data!=null && data.payloadSize()>32*PackageFile.MIB;
        // Include setup, driver initialization and a fresh execution interval.
        handler.postDelayed(timeout,disk?120000:data!=null && !cpu?Worker.EGL_MS+12000:8000);
        transfer=new Thread(()->{
            Parcel in=Parcel.obtain(),out=Parcel.obtain();
            File tmp=null;
            try {
                if(disk){
                    File dir=ui.getCacheDir();
                    if(dir.getUsableSpace()<data.payloadSize()+128L*PackageFile.MIB)
                        throw new IOException("Not enough space for unpacked libraries.");
                    tmp=File.createTempFile("launch",".tmp",dir);
                    try(FileOutputStream file=new FileOutputStream(tmp)){
                        prepareStore(data.writePayload(file.getChannel()));
                    }
                    try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(tmp,ParcelFileDescriptor.MODE_READ_ONLY)){
                        in.writeInt(1);
                        fd.writeToParcel(in,0);
                    }
                } else if(data!=null){
                    try(SharedMemory shm=SharedMemory.create("mach",data.payloadSize())){
                        ByteBuffer buf=shm.mapReadWrite();
                        try {prepareStore(data.writePayload(buf));} finally {SharedMemory.unmap(buf);}
                        if(!shm.setProtect(OsConstants.PROT_READ)) throw new IOException();
                        in.writeInt(0);
                        shm.writeToParcel(in,0);
                    }
                }
                if(data!=null){data.program=null;data.libraries.clear();}
                if(Thread.currentThread().isInterrupted()) return;
                if(data!=null){
                    in.writeInt(cpu?1:relay!=null?2:0);
                    if(relay!=null) in.writeStrongBinder(relay);
                    progress.writeToParcel(in,0);
                    in.writeByteArray(restore());
                }
                in.writeByteArray(arg);
                if(!remote.transact(data==null?Worker.TAP:Worker.RUN,in,out,0)) throw new IOException();
                out.readException();
                String text=new String(out.createByteArray(),StandardCharsets.UTF_8);
                if(Thread.currentThread().isInterrupted()) return;
                commit(out.createByteArray());
                handler.post(()->{
                    if(!bound) return;
                    pending=false;
                    handler.removeCallbacks(timeout);
                    ui.result(text.startsWith("Could not ") ? diagnostic(text) : text.startsWith("MPUI1\n")?text:text+relayInfo());
                    dispatch();
                });
            } catch(Exception e) {
                handler.post(()->fail("Launch error: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage())));
            } finally { if(tmp!=null) tmp.delete(); in.recycle(); out.recycle(); }
        },"package-transfer");
        transfer.start();
    }
}
