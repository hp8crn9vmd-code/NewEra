package com.newera.launcher.core;

/** Main-thread cache admission and sustained capacity policy.
 * A pre-trim load cannot repopulate the cache. Pressure is sticky until foreground recovery.
 */
public final class IconRetention {
    public static final int NORMAL_CAPACITY=160;
    public static final int LOW_CAPACITY=40;
    private enum Pressure { NORMAL, LOW, CRITICAL }
    private long generation;
    private boolean foreground=true;
    private Pressure pressure=Pressure.NORMAL;

    public long generation(){return generation;}

    public boolean canRetain(long stamp){
        return foreground && pressure!=Pressure.CRITICAL && stamp==generation;
    }

    public int capacity(){
        if(!foreground||pressure==Pressure.CRITICAL)return 0;
        return pressure==Pressure.LOW?LOW_CAPACITY:NORMAL_CAPACITY;
    }

    public void trim(boolean allowNew){
        generation++;
        if(!allowNew)pressure=Pressure.CRITICAL;
        else if(pressure==Pressure.NORMAL)pressure=Pressure.LOW;
    }

    public void foreground(boolean visible){
        if(foreground==visible && (!visible||pressure==Pressure.NORMAL))return;
        generation++;
        foreground=visible;
        if(visible)pressure=Pressure.NORMAL;
    }
}
