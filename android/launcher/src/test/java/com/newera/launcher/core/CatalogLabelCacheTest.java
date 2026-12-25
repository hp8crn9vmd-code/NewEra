package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class CatalogLabelCacheTest {
    private CatalogLabelCache.Key key(String pkg,long version,long updated,String paths,int id,String config){
        return new CatalogLabelCache.Key(pkg,version,updated,paths,id,config);
    }
    private CatalogLabelCache.Key a(){return key("a",1,100,"/a.apk",10,"en");}
    @Test public void onlyIdenticalResourceIdentityHits(){
        var c=new CatalogLabelCache(8,1000);long g=c.generation();
        c.put(a(),"English",g,20);
        assertEquals("English",c.get(a(),g,30));
        assertNull(c.get(key("b",1,100,"/a.apk",10,"en"),g,30));
        assertNull(c.get(key("a",2,100,"/a.apk",10,"en"),g,30));
        assertNull(c.get(key("a",1,101,"/a.apk",10,"en"),g,30));
        assertNull(c.get(key("a",1,100,"/split.apk",10,"en"),g,30));
        assertNull(c.get(key("a",1,100,"/a.apk",11,"en"),g,30));
        assertNull(c.get(key("a",1,100,"/a.apk",10,"different"),g,30));
    }
    @Test public void ttlIsNotExtendedByReads(){
        var c=new CatalogLabelCache(8,100);long g=c.generation();
        c.put(a(),"English",g,10);
        assertEquals("English",c.get(a(),g,109));
        assertNull(c.get(a(),g,110));
        assertEquals(0,c.size());
    }
    @Test public void invalidationRejectsInFlightResults(){
        var c=new CatalogLabelCache(8,100);long old=c.generation();
        c.put(a(),"Old",old,10);c.clear();
        c.put(a(),"Old",old,20);
        assertNull(c.get(a(),old,20));
        assertNull(c.get(a(),c.generation(),20));
        c.put(a(),"New",c.generation(),20);
        assertEquals("New",c.get(a(),c.generation(),21));
    }
    @Test public void boundedAccessOrderedCacheAndNoFailedLabels(){
        var c=new CatalogLabelCache(2,1000);long g=c.generation();
        var b=key("b",1,100,"/b.apk",10,"en");
        var d=key("d",1,100,"/d.apk",10,"en");
        c.put(a(),"A",g,10);c.put(b,"B",g,11);
        assertEquals("A",c.get(a(),g,12));
        c.put(d,"D",g,13);
        assertNull(c.get(b,g,14));assertEquals(2,c.size());
        c.put(b,"",g,14);c.put(b,null,g,14);c.put(b,"x".repeat(1025),g,14);
        assertNull(c.get(b,g,15));assertEquals(2,c.size());
    }
}
