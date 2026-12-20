// SPDX-License-Identifier: MIT
package dev.machpocket;

import java.io.*;
import java.util.Arrays;
import java.nio.file.*;

public final class LargeImport {
    public static void main(String[] args) throws Exception {
        PackageFile atlas=PackageFile.open(new File("build/runtime/Atlas.ipa"));
        if(atlas.payloadSize()<40*PackageFile.MIB) throw new AssertionError();
        try(FileOutputStream file=new FileOutputStream("build/atlas.bin")){
            atlas.writePayload(file.getChannel());
            if(file.getChannel().size()!=atlas.payloadSize()) throw new AssertionError();
        }
        System.out.println("Streamed Atlas payload: "+atlas.payloadSize());
        try{PackageFile.open(new File("build/runtime/Distant.ipa"));throw new AssertionError();}
        catch(IOException e){
            if(!e.getMessage().contains("Leaf.dylib (1) → _leaf")) throw e;
        }
        System.out.println("Distant import diagnostics passed");
        File dir=Files.createTempDirectory("import-test").toFile();
        final long[] last={-1};
        File ipa=PackageFile.copy(System.in,dir,-1,n->{
            if(n<last[0]) throw new AssertionError("progress moved backwards");
            last[0]=n;
        });
        try {
            if(ipa.length()<=512L*PackageFile.MIB || last[0]!=ipa.length()) throw new AssertionError();
            PackageFile sample=PackageFile.open(ipa);
            if(!Arrays.equals(sample.program,Files.readAllBytes(Paths.get("build/Orbit"))))
                throw new AssertionError("wrong binary");
            System.out.println("Large IPA passed: "+ipa.length()+" bytes, ARM64 "+sample.program.length);
        } finally { Files.delete(ipa.toPath()); }
        for(boolean cancel:new boolean[]{true,false}){
            try {
                PackageFile.copy(new ByteArrayInputStream(new byte[256]),dir,cancel?-1:Long.MAX_VALUE,n->{
                    if(cancel) throw new InterruptedIOException();
                });
                throw new AssertionError();
            } catch(IOException expected) {
                if(cancel!=(expected instanceof InterruptedIOException)) throw expected;
            }
            if(dir.list().length!=0) throw new AssertionError("partial file not removed");
        }
        byte[] raw=Files.readAllBytes(Paths.get("build/Orbit"));
        File fat=new File(dir,"universal");
        long offset=80L*PackageFile.MIB;
        try(RandomAccessFile f=new RandomAccessFile(fat,"rw")){
            f.writeInt(0xcafebabe);f.writeInt(1);
            f.writeInt(0x100000c);f.writeInt(0);f.writeInt((int)offset);f.writeInt(raw.length);f.writeInt(14);
            f.seek(offset);f.write(raw);
        }
        try {
            if(!Arrays.equals(PackageFile.open(fat).program,raw)) throw new AssertionError();
            try(RandomAccessFile f=new RandomAccessFile(fat,"rw")){f.write(raw);}
            try{PackageFile.open(fat);throw new AssertionError();}
            catch(IOException expected){
                if(!expected.getMessage().contains("ARM64 header read")) throw expected;
            }
        } finally {Files.delete(fat.toPath());}
        System.out.println("Large Fat slice and oversized image diagnostics passed");
        Files.delete(dir.toPath());
        System.out.println("Low space and cancellation cleanup passed");
    }
}
