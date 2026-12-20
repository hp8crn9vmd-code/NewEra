package com.headswap.desk.adcheck;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.LinkProperties;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.startapp.sdk.adsbase.Ad;
import com.startapp.sdk.adsbase.StartAppAd;
import com.startapp.sdk.adsbase.StartAppSDK;
import com.startapp.sdk.adsbase.adlisteners.AdEventListener;
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener;
import java.net.InetAddress;
import java.net.URL;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import javax.net.ssl.HttpsURLConnection;

public final class AdCheckActivity extends Activity {
    private static final String DEMO_ID = "205489527";
    private static volatile boolean sdkReady = false;
    private static boolean sdkStarted = false;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final StringBuilder log = new StringBuilder();
    private Button networkButton, loadButton, showButton;
    private TextView report;
    private StartAppAd loaded;
    private int ticket = 0;
    private boolean loading = false;
    private boolean showing = false;
    private boolean destroyed = false;
    private int dp(float v) { return (int)(getResources().getDisplayMetrics().density * v + .5f); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xff101a26);
        getWindow().setNavigationBarColor(0xff101a26);
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(0xff101a26);
        content.setPadding(dp(24), dp(24), dp(24), dp(24));
        scroll.setFillViewport(true);
        scroll.addView(content);
        content.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets s = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(s.left + dp(24), s.top + dp(16), s.right + dp(24), s.bottom + dp(24));
            return insets;
        });
        setContentView(scroll);
        label(content, "NEWERA / AD CHECK", 12, 0xff97c8d8);
        label(content, "Reward video test", 28, Color.WHITE);
        label(content, "Parked testing only. Disconnect from the car. This independent tool uses a demo ad ID and test ads. No Drive Reserve credit or revenue.", 16, 0xffc5d5e3);
        networkButton = button(content, "1. Check DNS + HTTPS", () -> checkNetwork());
        loadButton = button(content, "2. Load test reward video", () -> confirmTest());
        showButton = button(content, "3. Show test video", () -> showTest());
        showButton.setEnabled(false);
        button(content, "Copy report", () -> {
            ClipboardManager cm = (ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("NewEra Ad Check", log.toString()));
            Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show();
        });
        report = label(content, "", 14, 0xffe4edf3);
        report.setTextIsSelectable(true);
        report.setTypeface(android.graphics.Typeface.MONOSPACE);
        append("Ad Check 1.0.0 | SDK 5.5.2 | API " + Build.VERSION.SDK_INT);
        append("Demo ID " + DEMO_ID + " | TEST ONLY");
        append("No report is uploaded. DNS and HTTPS are not ad requests.");
    }

    private TextView label(LinearLayout parent, String text, int size, int color) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(size); t.setTextColor(color);
        t.setPadding(0, dp(8), 0, dp(8)); parent.addView(t);
        return t;
    }
    private Button button(LinearLayout parent, String title, Runnable task) {
        Button b = new Button(this);
        b.setAllCaps(false); b.setText(title); b.setTextSize(15);
        b.setMinHeight(dp(56)); b.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6); parent.addView(b, lp);
        b.setOnClickListener(v -> task.run());
        return b;
    }
    private void append(String line) {
        if (destroyed) return;
        log.append(line).append('\n');
        report.setText(log.toString());
    }
    private String networkDescription() {
        ConnectivityManager cm = (ConnectivityManager)getSystemService(Context.CONNECTIVITY_SERVICE);
        Network n = cm.getActiveNetwork();
        NetworkCapabilities c = cm.getNetworkCapabilities(n);
        if (c == null) return "NONE";
        LinkProperties lp = cm.getLinkProperties(n);
        String transport = c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi"
            : c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "Mobile"
            : "Other";
        return transport + " | validated=" + c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            + " | VPN=" + c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            + " | private DNS=" + (lp == null ? "unknown" : lp.isPrivateDnsActive());
    }
    private void checkNetwork() {
        if (destroyed || loading || showing) return;
        networkButton.setEnabled(false);
        loadButton.setEnabled(false);
        showButton.setEnabled(false);
        append("\nNetwork check | " + networkDescription());
        worker.execute(() -> {
            String dns;
            try { dns = ProbeResult.dns(InetAddress.getAllByName(ProbeResult.HOST)); }
            catch (Exception e) { dns = "FAILED: " + e.getClass().getSimpleName(); }
            String https;
            HttpsURLConnection conn = null;
            try {
                conn = (HttpsURLConnection) new URL("https://" + ProbeResult.HOST + "/").openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod("HEAD");
                conn.setConnectTimeout(8000); conn.setReadTimeout(8000);
                int code = conn.getResponseCode();
                https = code >= 100 && code <= 599 ? "HTTP " + code + " (responded)" : "NO_HTTP_RESPONSE";
            } catch (Exception e) {
                https = "FAILED: " + e.getClass().getSimpleName();
            } finally { if (conn != null) conn.disconnect(); }
            final String d = dns, h = https;
            ui.post(() -> {
                if (destroyed) return;
                append("DNS | " + d);
                append("HTTPS HEAD / | " + h);
                append("A response checks this host only, not an SDK ad or account approval.");
                networkButton.setEnabled(true); loadButton.setEnabled(true);
                showButton.setEnabled(loaded != null);
            });
        });
    }
    private void confirmTest() {
        if (loading || showing || destroyed) return;
        new AlertDialog.Builder(this)
            .setTitle("Run one SDK test?")
            .setMessage("Start.io's demo SDK will contact its test service and may collect its usual device/network data. No real ads, balance, or revenue are intended. Continue only while parked.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Run test", (d, w) -> startTest()).show();
    }
    private void startTest() {
        if (loading || showing || destroyed) return;
        loaded = null; loading = true; showButton.setEnabled(false);
        networkButton.setEnabled(false); loadButton.setEnabled(false);
        final int run = ++ticket;
        append("\nSDK test | " + networkDescription());
        try {
            // Disable unsolicited ads and enable the documented test flag before any explicit load.
            StartAppSDK.setTestAdsEnabled(true);
            StartAppAd.disableSplash();
            StartAppSDK.setUserConsent(this, "pas", System.currentTimeMillis(), false);
            StartAppSDK.getExtras(this).edit().putString("IABUSPrivacy_String","1YYN").apply();
            if (!sdkStarted) {
                StartAppSDK.initParams(getApplicationContext(), DEMO_ID)
                    .setReturnAdsEnabled(false)
                    .setCallback(() -> sdkReady = true).init();
                sdkStarted = true;
            }
            StartAppSDK.setTestAdsEnabled(true);
            waitReady(run, android.os.SystemClock.elapsedRealtime() + 20000);
        } catch (Exception e) {
            finishLoading(run, "SDK init FAILED: " + e.getClass().getSimpleName());
        }
    }
    private void waitReady(int run, long deadline) {
        if (!active(run)) return;
        if (sdkReady) { append("SDK init | READY"); requestAd(run); return; }
        if (android.os.SystemClock.elapsedRealtime() >= deadline) {
            finishLoading(run, "SDK init | TIMEOUT");
            return;
        }
        ui.postDelayed(() -> waitReady(run, deadline), 250);
    }
    private boolean active(int run) { return !destroyed && run == ticket && loading; }

    private void requestAd(int run) {
        if (!active(run)) return;
        try {
            StartAppSDK.setTestAdsEnabled(true);
            StartAppAd ad = new StartAppAd(this);
            ad.setVideoListener(() -> ui.post(() -> {
                if (!destroyed && ticket == run) append("VIDEO | COMPLETED (no credit)");
            }));
            ad.loadAd(StartAppAd.AdMode.REWARDED_VIDEO, new AdEventListener() {
                @Override public void onReceiveAd(Ad result) {
                    ui.post(() -> {
                        if (!active(run)) return;
                        loaded = ad;
                        finishLoading(run, "REWARDED VIDEO | LOADED");
                    });
                }
                @Override public void onFailedToReceiveAd(Ad result) {
                    ui.post(() -> finishLoading(run, "REWARDED VIDEO | FAILED | "
                        + ProbeResult.sdkError(result == null ? null : result.getErrorMessage())));
                }
            });
            ui.postDelayed(() -> finishLoading(run, "REWARDED VIDEO | TIMEOUT"), 45000);
        } catch (Exception e) {
            finishLoading(run, "REWARDED VIDEO | EXCEPTION: " + e.getClass().getSimpleName());
        }
    }
    private void finishLoading(int run, String result) {
        if (!active(run)) return;
        loading = false; append(result);
        loadButton.setEnabled(true); networkButton.setEnabled(true); showButton.setEnabled(loaded != null);
    }
    private void showTest() {
        if (loaded == null || showing || destroyed || !hasWindowFocus()) return;
        StartAppAd ad = loaded; loaded = null; showing = true;
        final int run = ticket;
        showButton.setEnabled(false); loadButton.setEnabled(false); networkButton.setEnabled(false);
        try {
            boolean accepted = ad.showAd(new AdDisplayListener() {
                @Override public void adDisplayed(Ad ad) { ui.post(() -> { if (!destroyed && run == ticket) append("DISPLAY | SHOWN"); }); }
                @Override public void adHidden(Ad ad) { ui.post(() -> finishShow(run, "DISPLAY | CLOSED")); }
                @Override public void adClicked(Ad ad) { /* No click logging. */ }
                @Override public void adNotDisplayed(Ad ad) { ui.post(() -> finishShow(run, "DISPLAY | FAILED")); }
            });
            if (!accepted) finishShow(run, "DISPLAY | REJECTED");
        } catch (Exception e) { finishShow(run, "DISPLAY | EXCEPTION: " + e.getClass().getSimpleName()); }
    }
    private void finishShow(int run, String result) {
        if (destroyed || !showing || run != ticket) return;
        showing = false; append(result);
        networkButton.setEnabled(true); loadButton.setEnabled(true);
    }
    @Override protected void onDestroy() {
        destroyed = true; ticket++; loaded = null;
        ui.removeCallbacksAndMessages(null); worker.shutdownNow();
        super.onDestroy();
    }
}
