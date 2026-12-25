package com.newera.launcher.core;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/** Versioned, bounded home-widget preferences. A draft never mutates the saved layout. */
public final class WidgetLayout {
    public enum Kind { CLOCK, NAVIGATION, FAVORITES, WEATHER, MUSIC, VOICE, CONNECTION, PHONE }
    /** Width in grid columns: 1..3, or FULL for the whole row. Spans wider than the grid are clamped. */
    public static final int FULL = 4;
    public record Widget(Kind kind, boolean visible, int span) {
        public Widget {
            if (span < 1 || span > FULL) throw new IllegalArgumentException("Span");
        }
        /** Compatibility form: wide means the whole row, compact one column. */
        public Widget(Kind kind, boolean visible, boolean wide) { this(kind, visible, wide ? FULL : 1); }
        public boolean wide() { return span == FULL; }
    }
    /** Columns for an available width: 1 below 640 dp, 2 below 960 dp, 3 from 960 dp. */
    public static int columns(int availableDp) { return availableDp >= 960 ? 3 : availableDp >= 640 ? 2 : 1; }
    /** Next width when cycling: 1, 2, 3 (where the grid allows) then FULL, then back to 1. */
    public static int nextSpan(int span, int columns) {
        if (span >= FULL) return 1;
        int next = span + 1;
        return next >= Math.max(1, columns) ? FULL : next;
    }
    public record Cell(Kind kind,int row,int column,int span) {}
    public record RenderPlan(int columns, List<Cell> cells) {
        public RenderPlan { cells = List.copyOf(cells); }
    }
    private final List<Widget> widgets;

    private WidgetLayout(List<Widget> widgets) { this.widgets=List.copyOf(widgets); }
    public static WidgetLayout defaults() {
        return new WidgetLayout(List.of(new Widget(Kind.CLOCK,true,false),
            new Widget(Kind.NAVIGATION,true,false),new Widget(Kind.MUSIC,true,false),new Widget(Kind.FAVORITES,true,true),
            new Widget(Kind.WEATHER,false,false),new Widget(Kind.VOICE,false,false),new Widget(Kind.CONNECTION,false,false),new Widget(Kind.PHONE,false,false)));
    }
    public List<Widget> widgets(){return widgets;}
    public WidgetLayout change(Kind kind,boolean visible,boolean wide){
        int span=wide?FULL:1;
        for(Widget w:widgets)if(w.kind()==kind&&w.wide()==wide)span=w.span();
        return change(kind,visible,span);
    }
    public WidgetLayout change(Kind kind,boolean visible,int span){
        List<Widget> result=new ArrayList<>(widgets);
        for(int i=0;i<result.size();i++)if(result.get(i).kind()==kind){
            result.set(i,new Widget(kind,visible,span));
            break;
        }
        if(result.stream().noneMatch(Widget::visible)) return this;
        return new WidgetLayout(result);
    }
    public WidgetLayout move(Kind kind,int delta){
        List<Widget> result=new ArrayList<>(widgets);
        for(int i=0;i<result.size();i++)if(result.get(i).kind()==kind){
            int target=(int)Math.max(0,Math.min(result.size()-1,(long)i+delta));
            result.add(target,result.remove(i));break;
        }
        return new WidgetLayout(result);
    }
    /** Move relative to a target identity, not a stale list index. */
    public WidgetLayout drop(Kind source,Kind target,boolean after){
        if(source==null||target==null||source==target)return this;
        List<Widget> result=new ArrayList<>(widgets);
        Widget moving=null;
        for(Widget w:result)if(w.kind()==source){moving=w;break;}
        if(moving==null)return this;
        result.remove(moving);
        for(int i=0;i<result.size();i++)if(result.get(i).kind()==target){
            result.add(i+(after?1:0),moving);
            return result.equals(widgets)?this:new WidgetLayout(result);
        }
        return this;
    }
    public RenderPlan renderPlan(int availableDp) {
        return new RenderPlan(columns(availableDp), cells(availableDp));
    }
    public List<Cell> cells(int availableDp){
        int columns=columns(availableDp);
        int row=0,column=0;
        List<Cell> result=new ArrayList<>();
        for(Widget w:widgets){
            if(!w.visible())continue;
            int span=w.wide()?columns:Math.min(w.span(),columns);
            if(column+span>columns){row++;column=0;}
            result.add(new Cell(w.kind(),row,column,span));
            column+=span;
            if(column==columns){row++;column=0;}
        }
        return List.copyOf(result);
    }
    public String encode(){
        StringBuilder b=new StringBuilder("v6");
        for(Widget w:widgets)b.append(';').append(w.kind().name()).append(',').append(w.visible()?1:0).append(',').append(w.span());
        return b.toString();
    }
    public static WidgetLayout decode(String raw){
        if(raw==null||raw.length()>512)return defaults();
        String[] parts=raw.split(";",-1);
        int expected=switch(parts[0]){case "v1"->4;case "v2"->5;case "v3"->6;case "v4"->7;case "v5","v6"->8;default->0;};
        boolean spans=parts[0].equals("v6");
        if(expected==0||parts.length!=expected+1)return defaults();
        List<Widget> items=new ArrayList<>();
        EnumSet<Kind> seen=EnumSet.noneOf(Kind.class);
        try{
            for(int i=1;i<parts.length;i++){
                String[] fields=parts[i].split(",",-1);
                if(fields.length!=3||!flag(fields[1]))return defaults();
                int span;
                if(spans){
                    if(fields[2].length()!=1||fields[2].charAt(0)<'1'||fields[2].charAt(0)>'0'+FULL)return defaults();
                    span=fields[2].charAt(0)-'0';
                }else{
                    if(!flag(fields[2]))return defaults();
                    span=fields[2].equals("1")?FULL:1;
                }
                Kind kind=Kind.valueOf(fields[0]);
                if(kind.ordinal()>=expected||!seen.add(kind))return defaults();
                items.add(new Widget(kind,fields[1].equals("1"),span));
            }
        }catch(IllegalArgumentException invalid){return defaults();}
        if(expected==4)items.add(new Widget(Kind.MUSIC,false,true));
        if(expected<=5)items.add(new Widget(Kind.VOICE,false,false));
        if(expected<=6)items.add(new Widget(Kind.CONNECTION,false,false));
        if(expected<=7)items.add(new Widget(Kind.PHONE,false,false));
        return items.stream().anyMatch(Widget::visible)?new WidgetLayout(items):defaults();
    }
    private static boolean flag(String s){return s.equals("0")||s.equals("1");}
}
