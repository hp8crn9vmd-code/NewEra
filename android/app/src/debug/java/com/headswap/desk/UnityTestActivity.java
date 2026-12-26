package com.headswap.desk;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.widget.*;
import com.unity3d.ads.*;
import com.unity3d.services.banners.*;

/** Manual integration checks only. No real credit or live mode. */
public final class UnityTestActivity extends Activity {
    private static final String GAME = "800559910";
    private static final String VIDEO = "BP_Rewarded_Android";
    private static final String STRIP = "BP_Banner_Android";
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView status, bannerStatus;
    private Button load, show;
    private FrameLayout slot;
    private BannerView banner;
    private int attempt;
    private boolean ready;

    private boolean allowed() {
        return getDisplay() != null && getDisplay().getDisplayId() == Display.DEFAULT_DISPLAY
            && !CarLifeState.INSTANCE.getRunning() && !isFinishing() && !isDestroyed();
    }
    private final Runnable guard = new Runnable() {
        public void run() {
            if (!allowed()) { finish(); return; }
            main.postDelayed(this, 400);
        }
    };
    private void update(int id, Runnable action) {
        runOnUiThread(() -> { if (id == attempt && allowed()) action.run(); });
    }
    private TextView line(LinearLayout column, String label, int size) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setGravity(Gravity.CENTER);
        view.setPadding(12, 24, 12, 24);
        column.addView(view, -1, -2);
        return view;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!allowed()) { finish(); return; }
        ScrollView root = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(col);
        line(col, "NewEra • Unity Ads test", 23);
        line(col, "Park first and disconnect the car. Load contacts Unity and may send device and advertising identifiers. Test only. No time credit.", 16);
        load = new Button(this);
        load.setText("Load test ads");
        col.addView(load);
        status = line(col, "Video • idle", 16);
        show = new Button(this);
        show.setText("Watch test video");
        show.setEnabled(false);
        col.addView(show);
        bannerStatus = line(col, "Banner • idle", 16);
        slot = new FrameLayout(this);
        col.addView(slot, -2, -2);
        setContentView(root);
        load.setOnClickListener(v -> startTest());
        show.setOnClickListener(v -> play());
    }
    private void clearBanner() {
        if (banner != null) {
            banner.setListener(null);
            slot.removeAllViews();
            banner.destroy();
            banner = null;
        }
    }
    private void startTest() {
        if (!allowed() || !hasWindowFocus()) return;
        int id = ++attempt;
        clearBanner();
        ready = false;
        show.setEnabled(false);
        load.setEnabled(false);
        status.setText("Initializing Unity in test mode…");
        bannerStatus.setText("Banner • waiting");
        main.postDelayed(() -> update(id, () -> {
            if (!load.isEnabled() && !ready) {
                ++attempt;
                status.setText("Initialization or video load timed out");
                bannerStatus.setText("Banner • stopped");
                clearBanner();
                load.setEnabled(true);
            }
        }), 45000);
        UnityAds.initialize(getApplicationContext(), GAME, true, new IUnityAdsInitializationListener() {
            public void onInitializationComplete() { update(id, () -> requestAds(id)); }
            public void onInitializationFailed(UnityAds.UnityAdsInitializationError error, String message) {
                update(id, () -> {
                    status.setText("Init • " + error + " " + message);
                    bannerStatus.setText("Banner • not requested");
                    load.setEnabled(true);
                });
            }
        });
    }
    private void requestAds(int id) {
        status.setText("Video • loading");
        bannerStatus.setText("Banner • loading");
        banner = new BannerView(this, STRIP, new UnityBannerSize(320, 50));
        banner.setListener(new BannerView.IListener() {
            private void result(BannerView view, String value) {
                update(id, () -> { if (view == banner) bannerStatus.setText("Banner • " + value); });
            }
            public void onBannerLoaded(BannerView v) { result(v, "loaded"); }
            public void onBannerShown(BannerView v) { result(v, "shown"); }
            public void onBannerFailedToLoad(BannerView v, BannerErrorInfo e) { result(v, e.errorCode + " " + e.errorMessage); }
            public void onBannerClick(BannerView v) {}
            public void onBannerLeftApplication(BannerView v) {}
        });
        slot.addView(banner);
        banner.load();
        UnityAds.load(VIDEO, new UnityAdsLoadOptions(), new IUnityAdsLoadListener() {
            public void onUnityAdsAdLoaded(String placement) {
                if (!VIDEO.equals(placement)) return;
                update(id, () -> {
                    ready = true;
                    status.setText("Video • ready");
                    show.setEnabled(true);
                    load.setEnabled(true);
                });
            }
            public void onUnityAdsFailedToLoad(String p, UnityAds.UnityAdsLoadError error, String message) {
                update(id, () -> {
                    status.setText("Video load • " + error + " " + message);
                    load.setEnabled(true);
                });
            }
        });
    }
    private void play() {
        if (!ready || !allowed() || !hasWindowFocus()) return;
        int id = ++attempt;
        ready = false;
        show.setEnabled(false);
        load.setEnabled(false);
        clearBanner();
        bannerStatus.setText("Banner • stopped for video");
        status.setText("Video • opening");
        UnityAds.show(this, VIDEO, new UnityAdsShowOptions(), new IUnityAdsShowListener() {
            private void done(String value) {
                update(id, () -> {
                    ++attempt;
                    status.setText(value);
                    load.setEnabled(true);
                });
            }
            public void onUnityAdsShowStart(String p) {}
            public void onUnityAdsShowClick(String p) {}
            public void onUnityAdsShowFailure(String p, UnityAds.UnityAdsShowError error, String message) {
                done("Video show • " + error + " " + message);
            }
            public void onUnityAdsShowComplete(String p, UnityAds.UnityAdsShowCompletionState result) {
                done(VIDEO.equals(p) && result == UnityAds.UnityAdsShowCompletionState.COMPLETED
                    ? "Video completed • test reward confirmed" : "No reward • " + result);
            }
        });
    }
    @Override protected void onResume() {
        super.onResume();
        guard.run();
    }
    @Override protected void onPause() {
        main.removeCallbacks(guard);
        super.onPause();
    }
    @Override protected void onDestroy() {
        ++attempt;
        main.removeCallbacksAndMessages(null);
        clearBanner();
        super.onDestroy();
    }
}
