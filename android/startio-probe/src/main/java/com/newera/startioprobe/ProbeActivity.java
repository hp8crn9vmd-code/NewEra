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
    private static final String HOST = "sdk-exchange.startappservice.com";
    private void inspectNetwork() {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        android.net.LinkProperties lp = cm.getLinkProperties(cm.getActiveNetwork());
        if(lp != null) {
            report("DNS servers: " + lp.getDnsServers());
            if(android.os.Build.VERSION.SDK_INT >= 28) report("Private DNS: " + lp.isPrivateDnsActive() + " / " + lp.getPrivateDnsServerName());
        }
        if(android.os.Build.VERSION.SDK_INT >= 29) {
            for(int type : new int[]{1,28,5}) {
                final int t = type;
                android.net.DnsResolver.getInstance().rawQuery(cm.getActiveNetwork(), HOST, 1, t, 0,
                    java.util.concurrent.Executors.newSingleThreadExecutor(), null,
                    new android.net.DnsResolver.Callback<byte[]>() {
                        public void onAnswer(byte[] a, int rcode) { report("Android raw DNS type " + t + ": rcode=" + rcode + ", answers=" + (a.length>=8?((a[6]&255)*256+(a[7]&255)):-1)); }
                        public void onError(android.net.DnsResolver.DnsException e) { report("Android raw DNS type " + t + ": error=" + e.code); }
                    });
            }
        }
    }
    private void deepCheck() {
        for(String name : new String[]{HOST, "sdk-exchange.startappelb.com", "_r53-sdk-exchange-me.startappelb.com", "oke-fra-prod-ms-weight-lb.startappelb.com", "oke-sin-cni-ms-weight-lb.startappelb.com", "example.com"}) {
            try { report("Host lookup "+name+": "+java.util.Arrays.toString(InetAddress.getAllByName(name))); }
            catch(Exception e) { report("Host lookup "+name+": "+e.getClass().getSimpleName()); }
        }
        for(String provider : new String[]{"https://dns.google/resolve?name=", "https://cloudflare-dns.com/dns-query?name="}) {
            for(String type : new String[]{"A","AAAA","CNAME"}) {
                try {
                    HttpsURLConnection c = (HttpsURLConnection)new URL(provider+HOST+"&type="+type).openConnection();
                    c.setRequestProperty("Accept","application/dns-json");
                    c.setConnectTimeout(5000); c.setReadTimeout(5000);
                    try(java.io.InputStream in = c.getInputStream()) {
                        java.util.Scanner s = new java.util.Scanner(in).useDelimiter("\\A");
                        org.json.JSONObject j = new org.json.JSONObject(s.hasNext()?s.next():"{}");
                        org.json.JSONArray a = j.optJSONArray("Answer");
                        report(provider.split("/")[2]+" "+type+": status="+j.optInt("Status",-1)+" answers="+(a==null?0:a.length()));
                        if(a!=null) for(int i=0;i<a.length();i++) {
                            org.json.JSONObject record=a.getJSONObject(i);
                            report("  "+record.optInt("type")+" "+record.optString("data"));
                            if(record.optInt("type")==5) {
                                String alias=record.optString("data");
                                try { report("Alias lookup "+alias+": "+InetAddress.getAllByName(alias).length); }
                                catch(Exception e) { report("Alias lookup "+alias+": "+e.getClass().getSimpleName()); }
                            }
                        }
                    } finally { c.disconnect(); }
                } catch(Exception e) { report("DoH "+type+": "+e.getClass().getSimpleName()); }
            }
        }
        try {
            HttpsURLConnection c=(HttpsURLConnection)new URL("https://"+HOST+"/").openConnection();
            c.setRequestMethod("HEAD"); c.setConnectTimeout(5000); c.setReadTimeout(5000);
            try { report("System HTTPS: "+c.getResponseCode()); } finally { c.disconnect(); }
        } catch(Exception e) { report("System HTTPS: "+e.getClass().getSimpleName()); }
    }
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
            report("Probe v3 — test only, no commercial impressions or rewards");
            inspectNetwork();
            new Thread(this::deepCheck).start();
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
                    public void onFailedToReceiveAd(Ad value) { report("SDK load: FAILED"); String error = value == null ? "" : value.getErrorMessage(); if(error != null) report("SDK error category: " + (error.contains("GET") ? "GET request failed" : "other")); }
                });
            })).init();
            StartAppAd.disableSplash();
            new android.os.Handler(getMainLooper()).postDelayed(() -> report("60 seconds elapsed; if no result, SDK callback pending"),60000);
        });
    }
}
