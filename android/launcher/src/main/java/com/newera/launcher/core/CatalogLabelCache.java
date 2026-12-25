package com.newera.launcher.core;

import java.util.LinkedHashMap;

/** Small, process-local cache of plain English resource strings, never Android Resources.
 * Package identity and configuration are supplied by the current scan.
 * Invalidation is generation-fenced so a concurrent scan cannot restore stale entries.
 */
public final class CatalogLabelCache {
    public record Key(String packageName, long version, long updated, String paths,
                      int resourceId, String configuration) {}
    private record Value(String label, long savedAt) {}
    private final int limit;
    private final long ttlMs;
    private final LinkedHashMap<Key,Value> entries=new LinkedHashMap<>(16,.75f,true);
    private long generation;

    public CatalogLabelCache(int limit,long ttlMs){
        if(limit<=0||ttlMs<=0)throw new IllegalArgumentException();
        this.limit=limit;this.ttlMs=ttlMs;
    }
    public synchronized long generation(){return generation;}
    public synchronized String get(Key key,long stamp,long now){
        if(key==null||stamp!=generation)return null;
        Value value=entries.get(key);
        if(value==null)return null;
        if(now<value.savedAt()||now-value.savedAt()>=ttlMs){entries.remove(key);return null;}
        return value.label();
    }
    public synchronized void put(Key key,String label,long stamp,long now){
        if(key==null||stamp!=generation||label==null||label.isEmpty())return;
        // Avoid caching pathological labels; the actual catalog still exposes them.
        if(label.length()>1024)return;
        entries.put(key,new Value(label,now));
        while(entries.size()>limit)entries.remove(entries.keySet().iterator().next());
    }
    public synchronized void clear(){
        generation++;
        entries.clear();
    }
    public synchronized int size(){return entries.size();}
}
