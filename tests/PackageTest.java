package dev.machpocket;
import java.io.*;
import java.util.Arrays;
import java.nio.file.*;
public class PackageTest {
    public static void main(String[] args) throws Exception {
        if(Scene.parse("MPUI1\nT00 Hint\tNote\n")==null || Scene.parse("MPUI1\nT00 no delimiter\n")!=null)
            throw new AssertionError("field scene");
        byte[] event=Scene.event(4,new String[]{null,"Я","", "🚀"});
        if(event.length!=13 || event[0]!=4 || event[1]!=1 || event[2]!=2 || event[6]!=0 || event[8]!=4)
            throw new AssertionError("field encoding");
        try {Scene.event(3,new String[]{"Я".repeat(128)});throw new AssertionError("oversized field");}
        catch(IllegalArgumentException expected){}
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
        if(Scene.parse("MPUI1\nH00 \nB01 Show\n")==null) throw new AssertionError();
        if(Scene.parse("MPUI1\nI00 heart.fill\nL01 Pulse   /   000\nB02 One more\nB03 Reset\n")==null ||
           Scene.parse("MPUI1\nB09 test\n")!=null || Scene.parse("console")!=null) throw new AssertionError();
        PackageFile linked=PackageFile.open(new File("build/assets/Linked.ipa"));
        if(!"Linked".equals(linked.title) || !"1.0".equals(linked.version) ||
           !"dev.machpocket.linked".equals(linked.bundle) ||
           !Compatibility.inspect(linked.program,linked.libraries.keySet()).contains("Scale.dylib") ||
           !Arrays.equals(linked.program,Files.readAllBytes(Paths.get("build/Linked")))) throw new AssertionError();
        Files.write(Paths.get("build/payload.bin"),linked.payload());
        for(PackageFile app:new PackageFile[]{linked,PackageFile.open(new File("build/runtime/Keep.ipa"))}){
            byte[] expected=java.security.MessageDigest.getInstance("SHA-256").digest(app.payload());
            if(!Arrays.equals(expected,app.writePayload(java.nio.ByteBuffer.allocate(app.payloadSize()))))
                throw new AssertionError("Guest storage identity");
            try(java.nio.channels.WritableByteChannel sink=java.nio.channels.Channels.newChannel(OutputStream.nullOutputStream())){
                if(!Arrays.equals(expected,app.writePayload(sink))) throw new AssertionError("Disk identity");
            }
        }
        for(int variant:new int[]{0,1}){
            java.nio.ByteBuffer fat=java.nio.ByteBuffer.allocate(4096+raw.length);
            fat.putInt(0xcafebabe+variant).putInt(2).putInt(0x1000007);
            fat.position(variant==0?28:40);
            fat.putInt(0x100000c).putInt(0);
            if(variant==0) fat.putInt(4096).putInt(raw.length);
            else fat.putLong(4096).putLong(raw.length);
            fat.position(4096); fat.put(raw);
            if(!Arrays.equals(PackageFile.slice(fat.array()),raw)) throw new AssertionError();
            try {PackageFile.slice(Arrays.copyOf(fat.array(),4096));throw new AssertionError();}
            catch(IOException expected) {}
        }
        PackageFile orbit=PackageFile.open(new File("build/assets/Orbit.ipa"));
        if(!"Orbit".equals(orbit.title) || orbit.resource("Info.plist")==null ||
           orbit.resource("../x")!=null) throw new AssertionError();
        for(String invalid:new String[]{"bplist00","<!DOCTYPE plist [<!ENTITY x 'test'>]><plist/>"}){
            try {Plist.parse(invalid.getBytes()); throw new AssertionError();}
            catch(IOException expected) {}
        }
        PackageFile score=PackageFile.open(new File("build/assets/Score.ipa"));
        if(score.libraries.size()!=2 || !score.libraries.containsKey("@rpath/Up.dylib") ||
           !score.libraries.containsKey("@rpath/Down.framework/Down") ||
           !Compatibility.inspect(score.program,score.libraries.keySet()).contains("Down") ||
           Scene.parse("MPUI1\nD00 disabled\n")==null) throw new AssertionError();
        Files.write(Paths.get("build/score.bin"),score.payload());
        try { Compatibility.inspect(score.program); throw new AssertionError(); }
        catch(IOException expected) { if(!expected.getMessage().contains("Up.dylib")) throw expected; }
        PackageFile many=PackageFile.open(new File("build/Many.ipa"));
        if(many.candidates!=23 || many.libraries.size()!=13 ||
           many.libraries.keySet().stream().anyMatch(path->path.contains("Unused"))) throw new AssertionError();
        Files.write(Paths.get("build/many.bin"),many.payload());
        try {PackageFile.open(new File("build/Duplicate.ipa"));throw new AssertionError();}
        catch(IOException expected){
            if(!expected.getMessage().contains("Duplicate entry in IPA: @rpath/f1.dylib")) throw expected;
        }
        PackageFile runtime=PackageFile.open(new File("build/runtime/Runtime.ipa"));
        if(runtime.libraries.size()!=2 || !runtime.libraries.containsKey("@rpath/Leaf.dylib") ||
           !Compatibility.inspect(runtime.program,runtime.libraries.keySet()).contains("Unimplemented weak imports: WidgetKit")) throw new AssertionError();
        String report=Compatibility.inspect(runtime.program,runtime.libraries.keySet());
        if(!report.contains("_swift_slowAlloc") || !report.contains("__Znwm")) throw new AssertionError(report);
        Files.write(Paths.get("build/runtime.bin"),runtime.payload());
        PackageFile wire=PackageFile.open(new File("build/runtime/Wire.ipa"));
        if(!Compatibility.inspect(wire.program).contains("JavaScriptCore · chained import entries: 10")) throw new AssertionError();
        try{PackageFile.open(new File("build/runtime/Oversized.ipa"));throw new AssertionError();}
        catch(IOException e){
            if(!e.getMessage().contains("Leaf.dylib") || !e.getMessage().contains("_mid") || !e.getMessage().contains("_leaf")) throw e;
        }
        try{PackageFile.open(new File("build/runtime/Missing.ipa"));throw new AssertionError();}
        catch(IOException e){
            String msg=e.getMessage();
            if(!msg.contains("(97)") || !msg.contains("Missing00.dylib") || !msg.contains("Missing96.dylib") || !msg.contains("Missing97.dylib")) throw e;
        }
        PackageFile atlas=PackageFile.open(new File("build/runtime/Atlas.ipa"));
        try(FileOutputStream file=new FileOutputStream("build/atlas.bin")){atlas.writePayload(file.getChannel());}
        PackageFile relay=PackageFile.open(new File("build/runtime/Relay.ipa"));
        Files.write(Paths.get("build/relay.bin"),relay.payload());
        for(String sample:new String[]{"Prism","PrismGL","Aurora","Tide","Drift"}){
            PackageFile app=PackageFile.open(new File("build/runtime/"+sample+".ipa"));
            if(sample.equals("Drift") && (app.resource("Dusk.jpg")[0]!=(byte)0xff ||
               app.resource("Balloon.png")[0]!=(byte)137 || app.resource("../Dusk.jpg")!=null))
                throw new AssertionError("bundle resources");
            if(!Compatibility.inspect(app.program).contains(sample.equals("Prism")?"CoreMedia":"OpenGLES")) throw new AssertionError();
        }
        System.out.println("Package tests passed");
    }
}
