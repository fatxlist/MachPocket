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
        System.out.println("Package tests passed");
    }
}
