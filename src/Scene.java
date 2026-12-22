// SPDX-License-Identifier: MIT
package dev.machpocket;

final class Scene {
    static String[] parse(String text) {
        if(!text.startsWith("MPUI1\n") || !text.endsWith("\n")) return null;
        String[] rows=text.substring(0,text.length()-1).split("\n",18);
        if(rows.length>17 || rows.length<2) return null;
        for(int i=1;i<rows.length;i++){
            String row=rows[i];
            if(row.length()<4 || !row.substring(0,4).matches("[LIBDH][0-9]{2} ") ||
                Integer.parseInt(row.substring(1,3))!=i-1) return null;
        }
        return rows;
    }
}
