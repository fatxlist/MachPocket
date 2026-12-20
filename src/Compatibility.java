// SPDX-License-Identifier: MIT
package dev.machpocket;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Compatibility {
    private static native int probe(String path,String symbol);
    private static final boolean HAS_PROBE=loadProbe();
    private static boolean loadProbe(){
        if(!"Dalvik".equals(System.getProperty("java.vm.name"))) return false;
        try {System.loadLibrary("pocket");return true;}
        catch(UnsatisfiedLinkError e){return false;}
    }
    private static final Set<String> LIBS=new HashSet<>(Arrays.asList(
        "/System/Library/Frameworks/OpenGLES.framework/OpenGLES",
        "/System/Library/Frameworks/CoreMedia.framework/CoreMedia",
        "/usr/lib/swift/libswiftFoundation.dylib","/usr/lib/swift/libswift_Concurrency.dylib",
        "/usr/lib/libsqlite3.dylib","/usr/lib/libz.1.dylib","/usr/lib/libiconv.2.dylib","/usr/lib/libxml2.2.dylib",
        "/System/Library/Frameworks/QuartzCore.framework/QuartzCore",
        "/System/Library/Frameworks/CoreText.framework/CoreText",
        "/System/Library/Frameworks/ImageIO.framework/ImageIO",
        "/usr/lib/libc++.1.dylib","/usr/lib/swift/libswiftCore.dylib",
        "/usr/lib/libSystem.B.dylib","/usr/lib/libobjc.A.dylib",
        "/System/Library/Frameworks/JavaScriptCore.framework/JavaScriptCore",
        "/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics",
        "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation",
        "/System/Library/Frameworks/Foundation.framework/Foundation",
        "/System/Library/Frameworks/UIKit.framework/UIKit"));
    static String inspect(byte[] data) throws IOException {
        return inspect(data,Collections.emptySet());
    }
    static String inspect(byte[] data,Set<String> libraries) throws IOException {
        return inspect(data,libraries,new LinkedHashSet<>());
    }
    static String inspect(byte[] data,Set<String> libraries,Set<String> required) throws IOException {
        return inspect(data,libraries,required,false);
    }
    static String inspect(byte[] data,Set<String> libraries,Set<String> required,boolean dylib) throws IOException {
        return inspect(data,libraries,required,dylib,null);
    }
    interface FixupReader { byte[] read(int offset,int size) throws IOException; }
    static String inspect(byte[] data,Set<String> libraries,Set<String> required,boolean dylib,FixupReader reader) throws IOException {
        ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        IOException invalid=new IOException("Corrupted Mach-O header.");
        if(data.length<32 || b.getInt(0)!=0xfeedfacf || b.getInt(4)!=0x100000c ||
           (b.getInt(8)&0xffffff)>1 || b.getInt(12)!=(dylib?6:2) || (!dylib && (b.getInt(24)&0x200000)==0))
            throw new IOException(dylib?"An ARM64 Mach-O library is required.":"A single ARM64 Mach-O PIE executable is required. arm64e slices are unsupported.");
        int end=32+b.getInt(20),n=b.getInt(16),p=32;
        if(end<32 || end>data.length || n<1 || n>1024) throw invalid;
        int fix=0,fixSize=0;
        List<String> ordinals=new ArrayList<>();
        boolean ios=false,main=false,encrypted=false;
        List<String> libs=new ArrayList<>(),missing=new ArrayList<>(),weak=new ArrayList<>();
        for(int i=0;i<n;i++) {
            if(p>end-8) throw invalid;
            int cmd=b.getInt(p),len=b.getInt(p+4);
            if(len<8 || len>end-p || (len&7)!=0) throw invalid;
            if(cmd==0x32 && len>=24) ios=b.getInt(p+8)==2;
            if(cmd==0x25) ios=true;
            if(cmd==0x80000028 && len>=24) main=true;
            if(cmd==44 && len>=24 && b.getInt(p+16)!=0) encrypted=true;
            if(cmd==0x80000034 && len>=16){fix=b.getInt(p+8);fixSize=b.getInt(p+12);}
            if(cmd==12 || cmd==0x80000018 || cmd==0x8000001f) {
                if(len<24) throw invalid;
                int off=b.getInt(p+8);
                if(off<24 || off>=len) throw invalid;
                int j=off;
                while(j<len && j-off<512 && data[p+j]!=0) j++;
                if(j==len || j-off==512) throw invalid;
                String path=new String(data,p+off,j-off,StandardCharsets.UTF_8);
                String name=path.substring(path.lastIndexOf('/')+1);
                ordinals.add(path);
                if(cmd==0x8000001f) missing.add(name+" (re-export)");
                else if(!LIBS.contains(path) && !libraries.contains(path)){
                    if(cmd==0x80000018) weak.add(name);
                    else missing.add(name);
                }
                else {
                    if(!LIBS.contains(path)) required.add(path);
                    libs.add(name);
                }
            }
            p+=len;
        }
        if(p!=end) throw invalid;
        if(encrypted) throw new IOException("Encrypted file. Pick your own unencrypted build.");
        if(dylib && !ios) throw new IOException("Library is not built for iOS.");
        if(!ios || (!dylib && !main)) throw new IOException("Missing LC_MAIN entry point for iOS.");
        String optional=weak.isEmpty()?"":"\nUnimplemented weak imports: "+
            String.join(", ",weak);
        String symbols=imports(b,fix,fixSize,ordinals);
        if(!missing.isEmpty() && reader!=null && fix>=end && fixSize>=28){
            try {
                byte[] blob=reader.read(fix,fixSize);
                symbols=imports(ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN),0,blob.length,ordinals);
                if(symbols.isEmpty()) symbols="\nEmpty or unsupported chained import table.";
            } catch(java.io.InterruptedIOException e){throw e;}
            catch(IOException e){symbols="\nCould not read import table: "+e.getMessage();}
        }
        if(!missing.isEmpty()) throw new IOException("Unsupported required dependencies ("+missing.size()+")\n"+
                String.join(", ",missing)+optional+"\nRecognized: "+String.join(", ",libs)+symbols);
        return "ARM64  ·  iOS  ·  "+((data.length+1023)/1024)+" KiB\n"+
            (libs.isEmpty()?"No dynamic libraries":String.join(", ",libs))+optional+symbols+
            "\n\nHeader is compatible. Only selected methods are supported. Signature is not verified.";
    }

    // Diagnostics only. Inspect uncompressed chained imports within the fixup blob.
    private static String imports(ByteBuffer b,int start,int length,List<String> names){
        if((start!=0 && start<32) || length<28 || start>b.capacity()-length || b.getInt(start)!=0 ||
           b.getInt(start+24)!=0) return "";
        int format=b.getInt(start+20),step=format==1?4:format==2?8:format==3?16:0;
        int table=b.getInt(start+8),strings=b.getInt(start+12),count=b.getInt(start+16);
        if(step==0 || table<28 || strings<28 || count<1 || table+(long)count*step>strings ||
           strings>=length) return "";
        String js="";
        List<String> paths=names;
        names=new ArrayList<>(paths.size());
        for(String path:paths) names.add(path.substring(path.lastIndexOf('/')+1));
        int jsOrdinal=names.indexOf("JavaScriptCore")+1;
        if(jsOrdinal>0 && count<=262144 && names.lastIndexOf("JavaScriptCore")==jsOrdinal-1){
            int references=0;
            for(int i=0;i<count;i++)
                if((b.getInt(start+table+i*step)&(format==3?65535:255))==jsOrdinal) references++;
            js="\nJavaScriptCore · chained import entries: "+references;
        }
        boolean detailed=start==0;
        int mapped=0,unmapped=0,driver=0,unknown=0;
        Map<String,Integer> totals=new LinkedHashMap<>();
        Map<String,List<String>> samples=new LinkedHashMap<>();
        int scanned=Math.min(count,detailed?262144:8192);
        for(int i=0;i<scanned;i++){
            int p=start+table+i*step,raw=b.getInt(p);
            int ordinal=raw&(format==3?65535:255);
            if(ordinal<1 || ordinal>names.size()) continue;
            String name=names.get(ordinal-1);
            String path=paths.get(ordinal-1);
            boolean builtin=LIBS.contains(path);
            totals.put(name,totals.getOrDefault(name,0)+1);
            int off=format==3?b.getInt(p+4):raw>>>9;
            if(off<0 || off>=length-strings) continue;
            int pos=start+strings+off,end=pos;
            while(end<start+length && end-pos<512 && b.get(end)>32 && b.get(end)<127) end++;
            if(end==pos) continue;
            boolean complete=end<start+length && b.get(end)==0;
            String symbol=new String(b.array(),pos,end-pos,StandardCharsets.US_ASCII);
            int state=-1;
            if(complete && builtin && HAS_PROBE) state=probe(path,symbol);
            else if(!builtin && (path.startsWith("/usr/lib/") || path.startsWith("/System/"))) state=0;
            String mark="";
            switch(state){
                case 0: unmapped++;mark="[missing] ";break;
                case 1: mapped++;mark="[bridge] ";break;
                case 2: driver++;mark="[EGL] ";break;
                default: unknown++;
            }
            if(!detailed && !samples.containsKey(name) && samples.size()>=16) continue;
            List<String> list=samples.computeIfAbsent(name,k->new ArrayList<>());
            if(list.size()>=(detailed?8:4)) continue;
            list.add(mark+symbol.substring(0,Math.min(96,symbol.length()))+
                     (!complete || symbol.length()>96?"…":""));
        }
        if(HAS_PROBE) js+="\nSymbol lookup · bridge "+mapped+" · EGL "+driver+
            " · missing "+unmapped+" · unchecked "+unknown;
        StringBuilder text=new StringBuilder();
        samples.forEach((name,list)->{
            if(text.length()>48000) return;
            text.append("\n").append(name);
            if(detailed) text.append(" (").append(totals.get(name)).append(")");
            text.append(" → ").append(String.join(", ",list));
        });
        if(text.length()>48000) text.append("\nList truncated.");
        if(detailed) js+="\nImport records scanned: "+scanned+" of "+count;
        return js+(text.length()==0?"":"\nSample imports"+text);
    }
}
