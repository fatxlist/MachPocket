// SPDX-License-Identifier: MIT
package dev.machpocket;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Compatibility {
    private static final Set<String> LIBS=new HashSet<>(Arrays.asList(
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
        ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        IOException invalid=new IOException("Повреждён заголовок Mach-O.");
        if(data.length<32 || b.getInt(0)!=0xfeedfacf || b.getInt(4)!=0x100000c ||
           (b.getInt(8)&0xffffff)>1 || b.getInt(12)!=(dylib?6:2) || (!dylib && (b.getInt(24)&0x200000)==0))
            throw new IOException(dylib?"Нужна библиотека ARM64 Mach-O.":"Нужен один исполняемый ARM64 Mach-O PIE. Срезы arm64e не поддерживаются.");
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
                ordinals.add(name);
                if(cmd==0x8000001f) missing.add(name+" (реэкспорт)");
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
        if(encrypted) throw new IOException("Файл зашифрован. Выберите собственную незашифрованную сборку.");
        if(dylib && !ios) throw new IOException("Библиотека не для iOS.");
        if(!ios || (!dylib && !main)) throw new IOException("Не найдена точка входа LC_MAIN для iOS.");
        String optional=weak.isEmpty()?"":"\nНеобязательные без реализации: "+
            String.join(", ",weak);
        String symbols=imports(b,fix,fixSize,ordinals);
        if(!missing.isEmpty()) throw new IOException("Не поддерживаются обязательные зависимости ("+missing.size()+")\n"+
                String.join(", ",missing)+optional+"\nРаспознаны: "+String.join(", ",libs)+symbols);
        return "ARM64  ·  iOS  ·  "+((data.length+1023)/1024)+" КиБ\n"+
            (libs.isEmpty()?"Без динамических библиотек":String.join(", ",libs))+optional+symbols+
            "\n\nЗаголовок совместим. Поддерживаются только отдельные методы. Подпись не проверяется.";
    }

    // Diagnostics only. Inspect uncompressed chained imports within the fixup blob.
    private static String imports(ByteBuffer b,int start,int length,List<String> names){
        if(start<32 || length<28 || start>b.capacity()-length || b.getInt(start)!=0 ||
           b.getInt(start+24)!=0) return "";
        int format=b.getInt(start+20),step=format==1?4:format==2?8:format==3?16:0;
        int table=b.getInt(start+8),strings=b.getInt(start+12),count=b.getInt(start+16);
        if(step==0 || table<28 || strings<28 || count<1 || table+(long)count*step>strings ||
           strings>=length) return "";
        String js="";
        int jsOrdinal=names.indexOf("JavaScriptCore")+1;
        if(jsOrdinal>0 && count<=262144 && names.lastIndexOf("JavaScriptCore")==jsOrdinal-1){
            int references=0;
            for(int i=0;i<count;i++)
                if((b.getInt(start+table+i*step)&(format==3?65535:255))==jsOrdinal) references++;
            js="\nJavaScriptCore · записей в chained imports: "+references;
        }
        Map<String,List<String>> samples=new LinkedHashMap<>();
        for(int i=0;i<Math.min(count,8192) && samples.size()<=16;i++){
            int p=start+table+i*step,raw=b.getInt(p);
            int ordinal=raw&(format==3?65535:255);
            if(ordinal<1 || ordinal>names.size()) continue;
            String name=names.get(ordinal-1);
            if(Arrays.asList("libSystem.B.dylib","libobjc.A.dylib","Foundation","UIKit").contains(name)) continue;
            int off=format==3?b.getInt(p+4):raw>>>9;
            if(off<0 || off>=length-strings) continue;
            List<String> list=samples.computeIfAbsent(name,k->new ArrayList<>());
            if(list.size()>=4) continue;
            int pos=start+strings+off,end=pos;
            while(end<start+length && end-pos<96 && b.get(end)>32 && b.get(end)<127) end++;
            if(end>pos && end<start+length && (b.get(end)==0 || end-pos==96))
                list.add(new String(b.array(),pos,end-pos,StandardCharsets.US_ASCII)+(end-pos==96?"…":""));
        }
        StringBuilder text=new StringBuilder();
        samples.forEach((name,list)->{
            if(!list.isEmpty()) text.append("\n").append(name).append(" → ").append(String.join(", ",list));
        });
        return js+(text.length()==0?"":"\nПримеры импортов"+text);
    }
}
