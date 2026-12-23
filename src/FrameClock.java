// SPDX-License-Identifier: MIT
package dev.machpocket;

// Choreographer frame times estimate missed refresh opportunities. They do
// not say when SurfaceFlinger actually scanned a buffer out to the display.
final class FrameClock {
    long frames,missed,first,last,worst,firstSwap,lastSwap;
    private double lastHz;
    long worstQueue,worstDraw,worstWake,worstSwap,lateFrames,rateChanges;
    long gapStart,gapQueue,gapDraw,gapWait,gapWake,gapSwap;
    private long previousSwapCost;
    // All timestamps are in the System.nanoTime timebase. For a missed
    // tick, the preceding swap can delay the next submission.
    void sample(long submitted,long started,long ready,long tick,long awake,long swapped,double hz){
        long queue=started-submitted,draw=ready-started,wake=Math.max(0,awake-tick),swap=swapped-awake;
        worstQueue=Math.max(worstQueue,queue);
        worstDraw=Math.max(worstDraw,draw);
        worstWake=Math.max(worstWake,wake);
        worstSwap=Math.max(worstSwap,swap);
        if(frames>0 && tick-last>worst){
            gapStart=submitted-lastSwap;
            gapQueue=queue;
            gapDraw=draw;
            gapWait=awake-ready;
            gapWake=wake;
            gapSwap=previousSwapCost;
        }
        previousSwapCost=swap;
        record(tick,swapped,hz);
    }
    String diagnostics(){
        return String.format(java.util.Locale.US,
            "\nLate intervals: %d · rate changes: %d"+
            "\nMax ms · queue %.2f · commands %.2f · tick to wake %.2f · swap %.2f"+
            "\nLongest gap context (ms) · previous swap %.2f · until submission %.2f · queue %.2f · commands %.2f · wait %.2f · tick to wake %.2f",
            lateFrames,rateChanges,worstQueue/1e6,worstDraw/1e6,worstWake/1e6,worstSwap/1e6,
            gapSwap/1e6,gapStart/1e6,gapQueue/1e6,gapDraw/1e6,gapWait/1e6,gapWake/1e6);
    }
    void record(long tick,long swap,double hz){
        if(frames==0){
            first=tick;
            firstSwap=swap;
        } else {
            long delta=tick-last;
            worst=Math.max(worst,delta);
            if(hz>=10 && hz<=500 && Math.abs(lastHz-hz)<0.5){
                long skipped=Math.max(0,Math.round(delta*hz/1e9)-1);
                missed+=skipped;
                if(skipped>0) lateFrames++;
            } else if(Math.abs(lastHz-hz)>=0.5) rateChanges++;
        }
        lastHz=hz;
        last=tick;
        lastSwap=swap;
        frames++;
    }
    double tickMs(){return frames>1?(last-first)/1e6/(frames-1):0;}
    double swapsPerSecond(){return lastSwap>firstSwap?(frames-1)*1e9/(lastSwap-firstSwap):0;}
}
