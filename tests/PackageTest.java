package dev.machpocket;
import java.io.*;
import java.util.Arrays;
import java.nio.file.*;
public class PackageTest {
    public static void main(String[] args) throws Exception {
        byte[] raw=Files.readAllBytes(Paths.get("build/Orbit"));
        for(String file:new String[]{"build/Orbit","build/assets/Orbit.ipa"})
            if(!Arrays.equals(raw,PackageFile.load(new FileInputStream(file)))) throw new AssertionError(file);
        for(byte[] b:new byte[][]{new byte[PackageFile.MAX+1],{'P','K',1,2}}) {
            try { PackageFile.load(new ByteArrayInputStream(b)); throw new AssertionError(); }
            catch(IOException expected) {}
        }
        byte[] pulse=PackageFile.load(new FileInputStream("build/assets/Pulse.ipa"));
        if(!Compatibility.inspect(pulse).contains("UIKit") ||
           !Compatibility.inspect(raw).contains("libSystem")) throw new AssertionError();
        byte[] large=Arrays.copyOf(pulse,2*1024*1024);
        if(PackageFile.load(new ByteArrayInputStream(large)).length!=large.length) throw new AssertionError();
        for(byte[] b:new byte[][]{new byte[16],Arrays.copyOf(pulse,128),new byte[512]}) {
            try { Compatibility.inspect(b); throw new AssertionError(); }
            catch(IOException expected) {}
        }
        if(Scene.parse("MPUI1\nI00 heart.fill\nL01 Pulse   /   000\nB02 Ещё один\nB03 Сбросить\n")==null ||
           Scene.parse("MPUI1\nB09 test\n")!=null || Scene.parse("console")!=null) throw new AssertionError();
        System.out.println("Package tests passed");
    }
}
