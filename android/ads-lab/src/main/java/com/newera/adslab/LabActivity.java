package com.newera.adslab;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import com.startapp.sdk.adsbase.*;
import com.startapp.sdk.adsbase.adlisteners.*;
public class LabActivity extends Activity {
 private TextView status;
 private Button load, show;
 private StartAppAd ad;
 private StartIoDnsCompat tunnel;
 private boolean destroyed;
 private void closeTunnel(){if(tunnel!=null){log(tunnel.evidence());tunnel.close();tunnel=null;}}
 private boolean ready, loaded;
 private void log(String s){ runOnUiThread(() -> status.append("\n"+s)); }
 @Override public void onCreate(Bundle b){
 super.onCreate(b);
 LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setPadding(32,48,32,32);
 status=new TextView(this); status.setText("NewEra Ads Lab V8 | SDK 6.0.0 | App ID 211578051");
 CheckBox consent=new CheckBox(this); consent.setText("I agree to request ads from Start.io (non-personalized).");
 CheckBox test=new CheckBox(this); test.setText("Test ads (select before initialization)");
 Button init=new Button(this); init.setText("1. Initialize");
 load=new Button(this); load.setText("2. Load rewarded ad"); load.setEnabled(false);
 show=new Button(this); show.setText("3. Display disabled in SDK6 diagnostic"); show.setEnabled(false);
 Button network=new Button(this); network.setText("Network diagnostics"); network.setOnClickListener(v->probe()); root.addView(network);
 root.addView(consent); root.addView(test); root.addView(init); root.addView(load); root.addView(show); Button copy=new Button(this); copy.setText("Copy complete diagnostic log"); copy.setOnClickListener(v->{android.content.ClipboardManager clipboard=getSystemService(android.content.ClipboardManager.class);clipboard.setPrimaryClip(android.content.ClipData.newPlainText("NewEra diagnostics",status.getText()));}); root.addView(copy); ScrollView scroll=new ScrollView(this); scroll.addView(status); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1)); setContentView(root);
 init.setOnClickListener(v->{ if(!consent.isChecked()){log("Consent required");return;} init.setEnabled(false); test.setEnabled(false); consent.setEnabled(false);
 new Thread(()->{
 StartIoDnsCompat.Preparation prep=StartIoDnsCompat.prepare(getApplicationContext());
 runOnUiThread(()->{
 if(destroyed){if(prep.tunnel!=null)prep.tunnel.close();return;}
 tunnel=prep.tunnel;
 log("DNS compatibility: "+prep.status);
 if(tunnel!=null)log("Tunnel active: "+tunnel.activate());
 StartAppSDK.setTestAdsEnabled(test.isChecked());
 StartAppSDK.setUserConsent(this,"pas",System.currentTimeMillis(),false);

 StartAppSDK.initParams(getApplicationContext(),"211578051").setCallback(()->runOnUiThread(()->{ready=true;load.setEnabled(true);log("SDK READY | "+(test.isChecked()?"TEST":"PRODUCTION"));})).init();
 new android.os.Handler(getMainLooper()).postDelayed(()->{closeTunnel();load.setEnabled(false);log("Diagnostic session ended; restart app to repeat");},120000);
 });}).start();
 });
 load.setOnClickListener(v->{if(!ready)return;load.setEnabled(false);show.setEnabled(false);loaded=false;ad=new StartAppAd(this);log("Loading REWARDED_VIDEO | SDK="+StartAppSDK.getVersion()+" | test="+StartAppSDK.isTestAdsEnabled()+" | initial state="+ad.getState());
 ad.loadAd(StartAppAd.AdMode.REWARDED_VIDEO,new AdEventListener(){
 public void onReceiveAd(Ad a){runOnUiThread(()->{loaded=true;show.setEnabled(false);load.setEnabled(true);log("LOAD SUCCESS (load-only SDK6 diagnostic) | state="+ad.getState()+" | ready="+ad.isReady());closeTunnel();load.setEnabled(false);});}
 public void onFailedToReceiveAd(Ad a){runOnUiThread(()->{load.setEnabled(true);log("LOAD FAILED: "+a.getErrorMessage()+" | state="+ad.getState()+" | ready="+ad.isReady()+" | belowMinCPM="+ad.isBelowMinCPM());closeTunnel();load.setEnabled(false);});}
 });});
 show.setOnClickListener(v->{if(!loaded)return;loaded=false;show.setEnabled(false);ad.setVideoListener(()->log("VIDEO COMPLETED (diagnostic only)"));boolean ok=ad.showAd();log("SHOW: "+ok);load.setEnabled(true);});
 }
 private static final String[] HOSTS={"sdk-exchange.startappservice.com","adsmetadata.startappservice.com","infoevent.startappservice.com","sdkdirect-rtb.startappnetwork.com"};
 private void configuredDns(String host){
 android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
 android.net.Network net=cm.getActiveNetwork();
 if(net==null){log("No active network");return;}
 android.net.LinkProperties lp=cm.getLinkProperties(net);
 log("Configured DNS servers: "+(lp==null?0:lp.getDnsServers().size())+" | Private DNS: "+(lp!=null && lp.isPrivateDnsActive()));
 android.net.DnsResolver.getInstance().query(net,host,android.net.DnsResolver.FLAG_NO_CACHE_LOOKUP,getMainExecutor(),null,new android.net.DnsResolver.Callback<java.util.List<java.net.InetAddress>>(){
 public void onAnswer(java.util.List<java.net.InetAddress> a,int rcode){log(host+" | Android DNS: rcode="+rcode+" addresses="+a.size()); if(!a.isEmpty()) new Thread(()->tlsProbe(net,a.get(0),host)).start();}
 public void onError(android.net.DnsResolver.DnsException e){log(host+" | Android DNS FAILED: "+e.code+" "+e.getMessage());}
 });
 }
 private void tlsProbe(android.net.Network net,java.net.InetAddress address,String host){
 try(java.net.Socket raw=net.getSocketFactory().createSocket()){
 raw.connect(new java.net.InetSocketAddress(address,443),8000);raw.setSoTimeout(8000);
 javax.net.ssl.SSLSocketFactory factory=(javax.net.ssl.SSLSocketFactory)javax.net.ssl.SSLSocketFactory.getDefault();
 try(javax.net.ssl.SSLSocket tls=(javax.net.ssl.SSLSocket)factory.createSocket(raw,host,443,true)){
 javax.net.ssl.SSLParameters params=tls.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");params.setServerNames(java.util.Collections.singletonList(new javax.net.ssl.SNIHostName(host)));tls.setSSLParameters(params);tls.startHandshake();
 log(host+" | TLS verified "+tls.getSession().getProtocol());
 tls.getOutputStream().write(("HEAD / HTTP/1.1\r\nHost: "+host+"\r\nConnection: close\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));tls.getOutputStream().flush();
 log(host+" | HTTPS root (not ad request): "+new java.io.BufferedReader(new java.io.InputStreamReader(tls.getInputStream())).readLine());
 }
 }catch(Exception e){log(host+" | TLS FAILED: "+e.getClass().getSimpleName()+": "+e.getMessage());}
 }
 private void probe(){
 for(String host:HOSTS){configuredDns(host);
 new Thread(()->{
 try { java.net.InetAddress[] addresses=java.net.InetAddress.getAllByName(host); log(host+" | System DNS OK: "+addresses.length+" addresses"); }
 catch(Exception e){log(host+" | System DNS FAILED: "+e.getClass().getSimpleName()+": "+e.getMessage());}
 try {
 javax.net.ssl.HttpsURLConnection c=(javax.net.ssl.HttpsURLConnection)new java.net.URL("https://"+host+"/").openConnection();
 c.setConnectTimeout(8000);c.setReadTimeout(8000);c.setInstanceFollowRedirects(false);
 try{log(host+" | HTTPS root probe (not ad request): HTTP "+c.getResponseCode());}finally{c.disconnect();}
 }catch(Exception e){log(host+" | HTTPS FAILED: "+e.getClass().getSimpleName()+": "+e.getMessage());}
 try { int p=checkSelfPermission("com.google.android.gms.permission.AD_ID");log("AD_ID permission: "+(p==0?"GRANTED":"NOT GRANTED")); }catch(Exception e){log("Permission check failed");}
 }).start();}
 }
 @Override protected void onDestroy(){destroyed=true;closeTunnel();super.onDestroy();}
}
