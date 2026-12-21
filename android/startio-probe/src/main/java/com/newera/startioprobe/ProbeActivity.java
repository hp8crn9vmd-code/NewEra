package com.newera.startioprobe;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import com.startapp.sdk.adsbase.*;
import com.startapp.sdk.adsbase.adlisteners.AdEventListener;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;

public class ProbeActivity extends Activity {
    private TextView log;
    private StartAppAd ad;
    private void report(String s) { runOnUiThread(() -> log.append(s + "\n")); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(1); layout.setPadding(24,24,24,24);
        Button b = new Button(this); b.setText("Run test ads and DNS checks");
        log = new TextView(this);
        layout.addView(b); layout.addView(log);
        ScrollView scroll = new ScrollView(this); scroll.addView(layout); setContentView(scroll);
        b.setOnClickListener(v -> {
            b.setEnabled(false);
            report("Test only — no commercial impressions or rewards");
            new Thread(() -> {
                try { report("System DNS: " + InetAddress.getAllByName("sdk-exchange.startappservice.com").length + " addresses"); }
                catch(Exception e) { report("System DNS: " + e.getClass().getSimpleName()); }
                try {
                    HttpsURLConnection c = (HttpsURLConnection)new URL("https://dns.google/resolve?name=sdk-exchange.startappservice.com&type=A").openConnection();
                    c.setConnectTimeout(8000); c.setReadTimeout(8000);
                    try (java.io.InputStream in = c.getInputStream()) {
                        java.util.Scanner scanner = new java.util.Scanner(in).useDelimiter("\\A");
                        org.json.JSONObject json = new org.json.JSONObject(scanner.hasNext()?scanner.next():"{}");
                        report("Google DNS: status=" + json.optInt("Status",-1) + ", answers=" + (json.optJSONArray("Answer")==null?0:json.optJSONArray("Answer").length()));
                    } finally { c.disconnect(); }
                } catch(Exception e) { report("Google DNS: " + e.getClass().getSimpleName()); }
            }).start();
            StartAppSDK.setTestAdsEnabled(true);
            StartAppSDK.initParams(getApplicationContext(), "205489527").setReturnAdsEnabled(false).setCallback(() -> runOnUiThread(() -> {
                report("SDK ready");
                ad = new StartAppAd(this);
                ad.loadAd(StartAppAd.AdMode.REWARDED_VIDEO, new AdEventListener() {
                    public void onReceiveAd(Ad value) { report("SDK load: SUCCESS"); }
                    public void onFailedToReceiveAd(Ad value) { report("SDK load: FAILED"); }
                });
            })).init();
            StartAppAd.disableSplash();
            new android.os.Handler(getMainLooper()).postDelayed(() -> report("60 seconds elapsed; if no result, SDK callback pending"),60000);
        });
    }
}
