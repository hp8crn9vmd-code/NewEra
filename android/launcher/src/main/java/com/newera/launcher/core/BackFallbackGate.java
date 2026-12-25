package com.newera.launcher.core;

/** Only a live back request may trigger its local fallback. Does not cancel host-side execution. */
public final class BackFallbackGate {
    public record Ticket(int session,long workspace,int splitOperation){}
    private Ticket active;
    public Ticket begin(int session,long workspace,int splitOperation){
        if(active!=null)return null;
        return active=new Ticket(session,workspace,splitOperation);
    }
    public boolean complete(Ticket ticket,int session,long workspace,int splitOperation){
        if(ticket==null||ticket!=active)return false;
        active=null;
        return ticket.session()==session && ticket.workspace()==workspace && ticket.splitOperation()==splitOperation;
    }
    public void invalidate(){active=null;}
}
