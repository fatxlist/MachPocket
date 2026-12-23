// SPDX-License-Identifier: MIT
package dev.machpocket;

import java.nio.*;
import java.nio.file.*;
import android.opengl.GLES30;

public class Replay {
    // The test host uses ImageIO in place of Android BitmapFactory. Read
    // both actual entries from the packaged IPA and premultiply PNG alpha.
    private static void upload(String name){
        if(!name.equals("Balloon.png") && !name.equals("Dusk.jpg")) throw new AssertionError();
        try(java.util.zip.ZipFile zip=new java.util.zip.ZipFile("build/runtime/Drift.ipa")){
            var image=javax.imageio.ImageIO.read(zip.getInputStream(zip.getEntry("Payload/Drift.app/"+name)));
            int w=image.getWidth(),h=image.getHeight();
            ByteBuffer data=ByteBuffer.allocateDirect(w*h*4);
            for(int y=0;y<h;y++) for(int x=0;x<w;x++){
                int c=image.getRGB(x,y),a=c>>>24;
                data.put((byte)(((c>>16)&255)*a/255)).put((byte)(((c>>8)&255)*a/255));
                data.put((byte)((c&255)*a/255)).put((byte)a);
            }
            data.flip();
            GLES30.glTexImage2D(0xde1,0,0x1908,w,h,0,0x1908,0x1401,data);
        } catch(java.io.IOException e){throw new AssertionError(e);}
    }
    public static void main(String[] args) throws Exception {
        FrameClock clock=new FrameClock();
        clock.record(0,100,60);
        clock.record(16666667,16666767,60);
        clock.record(50000000,50000100,60);
        if(clock.missed!=1 || clock.tickMs()!=25 || clock.swapsPerSecond()!=40) throw new AssertionError();
        clock.record(83333333,83333433,120);
        if(clock.missed!=1) throw new AssertionError("rate change");
        for(int i=1;i<=20000;i++) clock.record(83333333L+8333333L*i,83333433L+8333333L*i,120);
        if(clock.missed!=1 || clock.frames!=20004) throw new AssertionError("long run");
        FrameClock timing=new FrameClock();
        timing.sample(0,1,2,10000000,11000000,14000000,120);
        timing.sample(16000000,17000000,19000000,35000000,36000000,37000000,120);
        if(timing.lateFrames!=1 || timing.missed!=2 || timing.gapSwap!=3000000 ||
           timing.gapStart!=2000000 || timing.gapQueue!=1000000 || timing.gapDraw!=2000000 ||
           timing.gapWait!=17000000 || timing.gapWake!=1000000 || clock.rateChanges!=1 ||
           !timing.diagnostics().contains("Late intervals: 1")) throw new AssertionError("frame phases");
        boolean tide=System.getenv("TOUCH_TEST")!=null;
        boolean drift=System.getenv("DRIFT_TEST")!=null;
        GLES30.init();
        FrameStream stream=new FrameStream();
        if(drift) stream.textureSource=Replay::upload;
        ByteBuffer data=ByteBuffer.wrap(Files.readAllBytes(Paths.get("build/frames.bin"))).order(ByteOrder.LITTLE_ENDIAN);
        int start=0,mid=0;
        byte[] last=null;
        byte[] scratch=new byte[98304];
        while(data.hasRemaining()){
            byte[] batch=new byte[data.getInt()];
            data.get(batch);
            System.arraycopy(batch,0,scratch,0,batch.length);
            stream.run(scratch,batch.length,64,64);
            last=batch;
            int hash=GLES30.pixels();
            if(stream.batches==1) start=hash;
            if(stream.batches==(drift?61:tide?45:18)) mid=hash;
        }
        if(stream.batches!=(tide||drift?120:72) || start==mid) throw new AssertionError();
        System.out.println(stream.commands+" commands, "+stream.batches+" batches, moving frames passed");
        if(drift && stream.images!=2) throw new AssertionError("bundle texture count");
        if(tide){
            for(int i=0;i<5000;i++) stream.run(last,64,64);
            GLES30.pixels();
            System.out.println("5120 indexed frames passed");
            ByteBuffer bad=ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
            bad.putInt(25).putInt(9).putInt(0);
            try {stream.run(bad.array(),64,64);throw new AssertionError("index bounds");}
            catch(IllegalArgumentException expected){}
        }
        for(byte[] malformed:new byte[][]{{21,0,0,0},{1,0,0,0},{7,0,0,0,-1,-1,-1,-1}}){
            try {stream.run(malformed,64,64);throw new AssertionError();}
            catch(IllegalArgumentException | BufferUnderflowException expected){}
        }
    }
}
