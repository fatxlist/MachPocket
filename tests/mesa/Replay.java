// SPDX-License-Identifier: MIT
package dev.machpocket;

import java.nio.*;
import java.nio.file.*;
import android.opengl.GLES30;

public class Replay {
    public static void main(String[] args) throws Exception {
        GLES30.init();
        FrameStream stream=new FrameStream();
        ByteBuffer data=ByteBuffer.wrap(Files.readAllBytes(Paths.get("build/frames.bin"))).order(ByteOrder.LITTLE_ENDIAN);
        int start=0,mid=0;
        while(data.hasRemaining()){
            byte[] batch=new byte[data.getInt()];
            data.get(batch);
            stream.run(batch,64,64);
            int hash=GLES30.pixels();
            if(stream.batches==1) start=hash;
            if(stream.batches==18) mid=hash;
        }
        if(stream.batches!=72 || start==mid) throw new AssertionError();
        System.out.println(stream.commands+" commands, "+stream.batches+" batches, moving frames passed");
        for(byte[] malformed:new byte[][]{{21,0,0,0},{1,0,0,0},{7,0,0,0,-1,-1,-1,-1}}){
            try {stream.run(malformed,64,64);throw new AssertionError();}
            catch(IllegalArgumentException | BufferUnderflowException expected){}
        }
    }
}
