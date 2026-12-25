package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.newera.launcher.core.WidgetLayout.Kind.*;

public class WidgetDropTest {
    @Test public void dropBeforeAndAfterUsesIdentity(){
        var original=WidgetLayout.defaults();
        var first=original.drop(FAVORITES,CLOCK,false);
        assertEquals(FAVORITES,first.widgets().get(0).kind());
        var last=first.drop(FAVORITES,WEATHER,true);
        assertEquals(FAVORITES,last.widgets().get(4).kind());
        assertEquals(CLOCK,original.widgets().get(0).kind());
    }
    @Test public void invalidOrSelfDropIsNoop(){
        var original=WidgetLayout.defaults();
        assertSame(original,original.drop(CLOCK,CLOCK,true));
        assertSame(original,original.drop(null,CLOCK,true));
        assertSame(original,original.drop(CLOCK,null,false));
    }
    @Test public void eachPairPreservesAllSettingsAndSerialization(){
        int cases=0;
        for(var source:WidgetLayout.Kind.values())
            for(var target:WidgetLayout.Kind.values())
                for(boolean after:new boolean[]{false,true}){
                    var original=WidgetLayout.defaults().change(WEATHER,true,true).change(NAVIGATION,false,false).change(MUSIC,true,false).change(VOICE,true,true).change(CONNECTION,true,false).change(PHONE,true,true);
                    var draft=original.drop(source,target,after);
                    assertEquals(new java.util.HashSet<>(original.widgets()),new java.util.HashSet<>(draft.widgets()));
                    assertEquals(WidgetLayout.Kind.values().length,draft.widgets().size());
                    if(source!=target){
                        int a=-1,b=-1;
                        for(int i=0;i<draft.widgets().size();i++){
                            if(draft.widgets().get(i).kind()==source)a=i;
                            if(draft.widgets().get(i).kind()==target)b=i;
                        }
                        assertEquals(after?1:-1,a-b);
                    }
                    assertEquals(draft.widgets(),WidgetLayout.decode(draft.encode()).widgets());
                    cases++;
                }
        assertEquals(128,cases);
    }
}
