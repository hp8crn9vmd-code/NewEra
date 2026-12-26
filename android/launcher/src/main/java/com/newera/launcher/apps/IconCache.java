package com.newera.launcher.apps;

import android.content.ComponentName;
import android.content.Context;
import android.content.ComponentCallbacks2;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import com.newera.launcher.core.PendingIconLoads;

import com.newera.launcher.core.BoundedIconWork;

/** Loads activity icons off the main thread and keeps recent ones in memory. */
public final class IconCache {
    private final Context context;
    private final com.newera.launcher.core.IconRetention retention = new com.newera.launcher.core.IconRetention();
    private final LruCache<String, Drawable.ConstantState> cache = new LruCache<>(com.newera.launcher.core.IconRetention.NORMAL_CAPACITY);
    private final BoundedIconWork loader = new BoundedIconWork();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PendingIconLoads<ImageView> pending = new PendingIconLoads<>();
    private boolean closed;

    /** Large enough for a card of Home, small enough to keep many. */
    private final int size;

    public IconCache(Context context) {
        this.context = context.getApplicationContext();
        size = Math.max(96, Math.min(192, Math.round(112 * context.getResources().getDisplayMetrics().density)));
    }

    /** Delay before a view whose request found the worker queue full asks again. */
    static final long OVERLOAD_RETRY_MS = 250L;

    /** Called on the UI thread; one worker request serves all current views of a component. */
    public void into(ImageView view, ComponentName component) {
        if (closed) return;
        String key = component.flattenToString();
        view.setTag(key);
        Drawable.ConstantState cached = cache.get(key);
        if (cached != null) { view.setImageDrawable(cached.newDrawable(context.getResources()).mutate()); return; }
        view.setImageDrawable(null);
        request(view, component, key);
    }

    /** Join or start the worker request for a view still bound to [key]; the view's image is kept. */
    private void request(ImageView view, ComponentName component, String key) {
        var ticket = pending.add(key, view);
        if (ticket == null) return;
        final long stamp = retention.generation();
        boolean admitted = loader.submit(() -> {
            Drawable icon = null;
            try {
                icon = context.getPackageManager().getActivityIcon(component);
            } catch (PackageManager.NameNotFoundException | RuntimeException gone) {
                try {
                    icon = context.getPackageManager().getDefaultActivityIcon();
                } catch (RuntimeException unavailable) {
                    // Leave the icon empty and allow a later request to retry.
                }
            }
            Drawable result = icon == null ? null : UniformIcon.of(icon, context.getResources(), size);
            main.post(() -> {
                if (closed) return;
                var waiting = pending.complete(key, ticket);
                if (waiting == null || result == null) return;
                Drawable.ConstantState state = result.getConstantState();
                if (state != null && retention.canRetain(stamp)) cache.put(key, state);
                // Non-cloneable drawables must not share mutable bounds or callbacks.
                boolean used = false;
                for (ImageView target : waiting) {
                    if (!key.equals(target.getTag())) continue;
                    if (state != null) target.setImageDrawable(state.newDrawable(context.getResources()).mutate());
                    else if (!used) { target.setImageDrawable(result); used = true; }
                    else target.setImageDrawable(null);
                }
            });
        });
        if (!admitted) {
            // No worker owns this ticket. Show a generic icon (never cached) and ask again
            // shortly for each view still bound to this component, so a stationary grid tile
            // is not left with the placeholder once the queue drains.
            var waiting = pending.complete(key, ticket);
            if (waiting != null) for (ImageView target : waiting) {
                if (!key.equals(target.getTag())) continue;
                target.setImageResource(android.R.drawable.sym_def_app_icon);
                retryLater(target, component, key);
            }
        }
    }

    private void retryLater(ImageView view, ComponentName component, String key) {
        var weak = new java.lang.ref.WeakReference<>(view);
        main.postDelayed(() -> {
            ImageView target = weak.get();
            if (closed || target == null || !key.equals(target.getTag())) return;
            Drawable.ConstantState cached = cache.get(key);
            if (cached != null) { target.setImageDrawable(cached.newDrawable(context.getResources()).mutate()); return; }
            request(target, component, key);
        }, OVERLOAD_RETRY_MS);
    }

    /** Package broadcasts run on the UI thread. Do not accept a pre-update worker result. */
    public void invalidatePackage(String packageName) {
        if (closed || packageName == null || packageName.isEmpty()) return;
        var orphaned = pending.invalidatePackage(packageName);
        String prefix = packageName + "/";
        for (String key : cache.snapshot().keySet()) {
            if (key.startsWith(prefix)) cache.remove(key);
        }
        // Views waiting on an invalidated request would otherwise stay empty: request the
        // updated icon for those still bound to it. Already displayed icons are not refreshed.
        for (var entry : orphaned.entrySet()) {
            ComponentName component = ComponentName.unflattenFromString(entry.getKey());
            if (component == null) continue;
            for (ImageView target : entry.getValue()) {
                if (entry.getKey().equals(target.getTag())) request(target, component, entry.getKey());
            }
        }
    }

    /** Discard cache ownership without touching drawables already attached to visible views. */
    public void trimMemory(int level) {
        if (closed) return;
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            retention.trim(false);
            applyCapacity();
        } else if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            retention.trim(true);
            applyCapacity();
        }
    }

    public void foreground(boolean visible) {
        if (closed) return;
        retention.foreground(visible);
        applyCapacity();
    }

    private void applyCapacity(){
        int capacity=retention.capacity();
        if(capacity==0)cache.evictAll();
        else if(cache.maxSize()!=capacity)cache.resize(capacity);
    }

    /** Called on the UI thread. Late worker completions cannot update destroyed views. */
    public void shutdown() {
        if (closed) return;
        closed = true;
        pending.clear();
        cache.evictAll();
        loader.close();
        main.removeCallbacksAndMessages(null);
    }
}
