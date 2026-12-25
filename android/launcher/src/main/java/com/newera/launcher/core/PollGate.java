package com.newera.launcher.core;

/** Main-thread gate for a periodic host request. Invalidating its owner does not reset the rate limit. */
public final class PollGate {
    public static final class Ticket {
        private final int owner;
        private Ticket(int owner) { this.owner=owner; }
    }
    private Ticket active;
    private long lastStart=-1;

    public Ticket begin(int owner,long now,long interval) {
        if(active!=null || remainingDelay(now,interval)>0 || now<0 || interval<=0) return null;
        lastStart=now;
        return active=new Ticket(owner);
    }

    public boolean complete(Ticket ticket,int owner) {
        if(ticket==null || ticket!=active || ticket.owner!=owner)return false;
        active=null;
        return true;
    }

    public void invalidate(){active=null;}

    public long remainingDelay(long now,long interval){
        if(active!=null || lastStart<0 || interval<=0 || now<0)return 0;
        if(now<lastStart)return interval;
        return Math.max(0,interval-(now-lastStart));
    }
}
