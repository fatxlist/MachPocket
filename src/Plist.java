// SPDX-License-Identifier: MIT
package dev.machpocket;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;

// Decode just the top-level bundle strings. Never follow nested object graphs.
final class Plist {
    private final byte[] b;
    private final int width,ref,objects,table;
    private static final Set<String> keys=new HashSet<>(Arrays.asList(
        "CFBundleExecutable","CFBundleName","CFBundleDisplayName","CFBundleIdentifier","CFBundleShortVersionString"));
    private static IOException invalid(){return new IOException("Corrupted Info.plist.");}
    private int number(int p,int n) throws IOException {
        if(p<0 || n<1 || n>8 || p>b.length-n) throw invalid();
        long v=0;
        for(int i=0;i<n;i++){
            v=(v<<8)|(b[p+i]&255);
            if(v>b.length) throw invalid();
        }
        return (int)v;
    }
    private int offset(int id) throws IOException {
        if(id>=objects) throw invalid();
        int p=number(table+id*width,width);
        if(p<8 || p>=table) throw invalid();
        return p;
    }
    private int[] span(int p,int stride) throws IOException {
        int n=b[p++]&15;
        if(n==15){
            if(p>=table || (b[p]&0xfc)!=0x10) throw invalid();
            int len=1<<(b[p++]&3);
            n=number(p,len); p+=len;
        }
        if(n>4096 || p+n*stride>table) throw invalid();
        return new int[]{p,n};
    }
    private String string(int id) throws IOException {
        int p=offset(id),t=(b[p]&255)>>4;
        if(t!=5 && t!=6) return "";
        int unit=t==6?2:1;
        int[] s=span(p,unit);
        return new String(b,s[0],s[1]*unit,t==6?StandardCharsets.UTF_16BE:StandardCharsets.US_ASCII);
    }
    private Plist(byte[] raw,Map<String,String> out) throws IOException {
        b=raw;
        int tail=b.length-32;
        if(tail<8) throw invalid();
        width=b[tail+6]&255; ref=b[tail+7]&255;
        objects=number(tail+8,8); table=number(tail+24,8);
        if(width<1 || width>8 || ref<1 || ref>8 || table+objects*width>tail) throw invalid();
        int p=offset(number(tail+16,8));
        if((b[p]&240)!=208) throw invalid();
        int[] s=span(p,2*ref);
        for(int i=0;i<s[1];i++){
            String key=string(number(s[0]+i*ref,ref));
            if(keys.contains(key)) out.put(key,string(number(s[0]+(i+s[1])*ref,ref)));
        }
    }
    static Map<String,String> parse(byte[] raw) throws IOException {
        Map<String,String> out=new HashMap<>();
        if(raw.length>=8 && new String(raw,0,8,StandardCharsets.US_ASCII).equals("bplist00")){
            new Plist(raw,out);
            return out;
        }
        String xml=new String(raw,StandardCharsets.UTF_8);
        // Strip the standard public declaration before parsing, reject other declarations.
        xml=xml.replaceFirst("<!DOCTYPE\\s+plist\\s+PUBLIC[^<>\\[\\]]*>","");
        if(xml.contains("<!DOCTYPE") || xml.contains("<!ENTITY")) throw invalid();
        try {
            DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();
            f.setExpandEntityReferences(false);
            Document doc=f.newDocumentBuilder().parse(new org.xml.sax.InputSource(new StringReader(xml)));
            Element root=doc.getDocumentElement();
            if(!"plist".equals(root.getTagName())) throw invalid();
            Node dict=root.getFirstChild();
            while(dict!=null && dict.getNodeType()!=Node.ELEMENT_NODE) dict=dict.getNextSibling();
            if(dict==null || !"dict".equals(dict.getNodeName())) throw invalid();
            String key=null;
            for(Node node=dict.getFirstChild();node!=null;node=node.getNextSibling()){
                if(node.getNodeType()!=Node.ELEMENT_NODE) continue;
                if(node.getNodeName().equals("key")) key=node.getTextContent();
                else {
                    if(keys.contains(key) && node.getNodeName().equals("string")) out.put(key,node.getTextContent());
                    key=null;
                }
            }
            return out;
        } catch(Exception e){throw invalid();}
    }
}
