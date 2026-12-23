// SPDX-License-Identifier: MIT
package dev.machpocket;

final class Scene {
    static byte[] event(int action,String[] fields){
        java.io.ByteArrayOutputStream data=new java.io.ByteArrayOutputStream();
        data.write(action);
        for(int i=0;i<fields.length;i++){
            if(fields[i]==null) continue;
            byte[] value=fields[i].getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if(i>=16 || value.length>255 || fields[i].indexOf(0)>=0) throw new IllegalArgumentException();
            data.write(i);
            data.write(value.length);
            data.write(value,0,value.length);
        }
        return data.toByteArray();
    }
    static String[] parse(String text) {
        if(!text.startsWith("MPUI1\n") || !text.endsWith("\n")) return null;
        String[] rows=text.substring(0,text.length()-1).split("\n",18);
        if(rows.length>17 || rows.length<2) return null;
        for(int i=1;i<rows.length;i++){
            String row=rows[i];
            if(row.startsWith("T") && row.indexOf('\t',4)<0) return null;
            if(row.length()<4 || !row.substring(0,4).matches("[LIBDHT][0-9]{2} ") ||
                Integer.parseInt(row.substring(1,3))!=i-1) return null;
        }
        return rows;
    }
}
