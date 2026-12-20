// SPDX-License-Identifier: MIT
package dev.machpocket;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Compatibility {
    private static final Set<String> LIBS=new HashSet<>(Arrays.asList(
        "/usr/lib/libSystem.B.dylib","/usr/lib/libobjc.A.dylib",
        "/System/Library/Frameworks/Foundation.framework/Foundation",
        "/System/Library/Frameworks/UIKit.framework/UIKit"));
    static String inspect(byte[] data) throws IOException {
        return inspect(data,Collections.emptySet());
    }
    static String inspect(byte[] data,Set<String> libraries) throws IOException {
        return inspect(data,libraries,new LinkedHashSet<>());
    }
    static String inspect(byte[] data,Set<String> libraries,Set<String> required) throws IOException {
        ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        IOException invalid=new IOException("Повреждён заголовок Mach-O.");
        if(data.length<32 || b.getInt(0)!=0xfeedfacf || b.getInt(4)!=0x100000c ||
           (b.getInt(8)&0xffffff)>1 || b.getInt(12)!=2 || (b.getInt(24)&0x200000)==0)
            throw new IOException("Нужен один исполняемый ARM64 Mach-O PIE. Срезы arm64e не поддерживаются.");
        int end=32+b.getInt(20),n=b.getInt(16),p=32;
        if(end<32 || end>data.length || n<1 || n>1024) throw invalid;
        boolean ios=false,main=false,encrypted=false;
        List<String> libs=new ArrayList<>(),missing=new ArrayList<>();
        for(int i=0;i<n;i++) {
            if(p>end-8) throw invalid;
            int cmd=b.getInt(p),len=b.getInt(p+4);
            if(len<8 || len>end-p || (len&7)!=0) throw invalid;
            if(cmd==0x32 && len>=24) ios=b.getInt(p+8)==2;
            if(cmd==0x25) ios=true;
            if(cmd==0x80000028 && len>=24) main=true;
            if(cmd==44 && len>=24 && b.getInt(p+16)!=0) encrypted=true;
            if(cmd==12 || cmd==0x80000018 || cmd==0x8000001f) {
                if(len<24) throw invalid;
                int off=b.getInt(p+8);
                if(off<24 || off>=len) throw invalid;
                int j=off;
                while(j<len && j-off<512 && data[p+j]!=0) j++;
                if(j==len || j-off==512) throw invalid;
                String path=new String(data,p+off,j-off,StandardCharsets.UTF_8);
                String name=path.substring(path.lastIndexOf('/')+1);
                if((!LIBS.contains(path) && !libraries.contains(path)) || cmd!=12) missing.add(name);
                else {
                    if(!LIBS.contains(path)) required.add(path);
                    libs.add(name);
                }
            }
            p+=len;
        }
        if(p!=end) throw invalid;
        if(encrypted) throw new IOException("Файл зашифрован. Выберите собственную незашифрованную сборку.");
        if(!ios || !main) throw new IOException("Не найдена точка входа LC_MAIN для iOS.");
        if(!missing.isEmpty()) throw new IOException("Отсутствуют или не поддерживаются зависимости ("+missing.size()+")\n"+
                String.join(", ",missing.subList(0,Math.min(missing.size(),16))));
        return "ARM64  ·  iOS  ·  "+((data.length+1023)/1024)+" КиБ\n"+
            (libs.isEmpty()?"Без динамических библиотек":String.join(", ",libs))+
            "\n\nЗаголовок совместим. Поддерживаются только отдельные методы. Подпись не проверяется.";
    }
}
