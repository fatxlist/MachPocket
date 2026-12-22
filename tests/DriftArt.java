// SPDX-License-Identifier: MIT
// Generate original bundle resources at test build time.
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;
import javax.imageio.ImageIO;

class DriftArt {
    static Graphics2D g;
    static void canvas(BufferedImage img){
        g=img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
    }
    static void ink(int rgb){g.setColor(new Color(rgb));}
    static void sky() throws Exception {
        BufferedImage im=new BufferedImage(1024,1024,BufferedImage.TYPE_INT_RGB);
        canvas(im);
        g.setPaint(new LinearGradientPaint(0,0,0,1024,new float[]{0,.39f,.66f,1},
            new Color[]{new Color(0x15133f),new Color(0x74599f),new Color(0xff9e8d),new Color(0xffde94)}));
        g.fillRect(0,0,1024,1024);
        Random r=new Random(492);
        for(int i=0;i<380;i++){
            int x=r.nextInt(1024),y=r.nextInt(520),s=1+r.nextInt(3);
            g.setColor(new Color(255,244,209,40+r.nextInt(177)));
            g.fillOval(x,y,s,s);
            if(i%27==1){g.fillRect(x-5,y,11,1);g.fillRect(x,y-5,1,11);}
        }
        ink(0xffe6aa);g.fillOval(584,527,112,112);
        int[] colors={0xcf7391,0x985186,0x653e77,0x39285f,0x1d1b44,0x101432};
        for(int k=0;k<colors.length;k++){
            ink(colors[k]);
            Polygon ridge=new Polygon();
            ridge.addPoint(0,1024);
            for(int x=0;x<=1024;x+=8){
                double h=625+k*61+41*Math.sin(x*.012+k*3)+23*Math.sin(x*.029+k*1.6)+7*r.nextDouble();
                ridge.addPoint(x,(int)h);
            }
            ridge.addPoint(1024,1024);
            g.fillPolygon(ridge);
        }
        g.dispose();
        ImageIO.write(im,"jpg",new File("Dusk.jpg"));
    }
    static void balloon() throws Exception {
        BufferedImage im=new BufferedImage(512,512,BufferedImage.TYPE_INT_ARGB);
        canvas(im);
        ink(0x392039);
        g.setStroke(new BasicStroke(5));
        for(int i:new int[]{-1,1}) g.drawLine(256+i*43,379,256+i*24,444);
        g.fillRoundRect(221,433,70,51,13,13);
        ink(0xf39b49);g.fillRoundRect(226,439,60,37,8,8);
        ink(0x97433d);g.fillRect(226,448,60,7);
        ink(0xffd283);g.fillRoundRect(215,430,82,12,8,8);
        int[] palette={0x8c2146,0xff603e,0xffce70,0xfff0bc,0xed4638};
        for(int i=0;i<5;i++){
            double w=208-i*43;
            Path2D p=new Path2D.Double();
            p.moveTo(256,22);
            p.curveTo(256-w*.74,22,256-w,102,256-w,178);
            p.curveTo(256-w,270,256-w*.43,345,256-w*.22,390);
            p.lineTo(256+w*.22,390);
            p.curveTo(256+w*.43,345,256+w,270,256+w,178);
            p.curveTo(256+w,102,256+w*.74,22,256,22);
            p.closePath();
            ink(palette[i]);g.fill(p);
            g.setPaint(new GradientPaint(0,190,new Color(94,8,58,0),0,390,new Color(94,8,58,115)));
            g.fill(p);
        }
        ink(0x492542);g.fillRoundRect(208,385,96,18,8,8);
        ink(0xffc054);g.fillRoundRect(208,381,96,8,7,7);
        g.dispose();
        ImageIO.write(im,"png",new File("Balloon.png"));
    }
    public static void main(String[] args) throws Exception {sky();balloon();}
}
