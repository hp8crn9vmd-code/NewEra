package com.newera.launcher.core;

/** One physical weather request at a time, even across visibility or permission invalidation. */
public final class WeatherWork {
    public static final class Ticket {
        private final long generation;
        private Ticket(long generation){this.generation=generation;}
    }
    private long generation;
    private Ticket active;
    public Ticket begin(){
        if(active!=null)return null;
        return active=new Ticket(generation);
    }
    public void invalidate(){generation++;}
    public boolean complete(Ticket ticket){
        if(ticket==null||ticket!=active)return false;
        active=null;
        return ticket.generation==generation;
    }
}
