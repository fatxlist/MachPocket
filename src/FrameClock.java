// SPDX-License-Identifier: MIT
package dev.machpocket;

// Choreographer frame times estimate missed refresh opportunities. They do
// not say when SurfaceFlinger actually scanned a buffer out to the display.
final class FrameClock {
    long frames,missed,first,last,worst,firstSwap,lastSwap;
    private double lastHz;
    void record(long tick,long swap,double hz){
        if(frames==0){
            first=tick;
            firstSwap=swap;
        } else {
            long delta=tick-last;
            worst=Math.max(worst,delta);
            if(hz>=10 && hz<=500 && Math.abs(lastHz-hz)<0.5)
                missed+=Math.max(0,Math.round(delta*hz/1e9)-1);
        }
        lastHz=hz;
        last=tick;
        lastSwap=swap;
        frames++;
    }
    double tickMs(){return frames>1?(last-first)/1e6/(frames-1):0;}
    double swapsPerSecond(){return lastSwap>firstSwap?(frames-1)*1e9/(lastSwap-firstSwap):0;}
}
