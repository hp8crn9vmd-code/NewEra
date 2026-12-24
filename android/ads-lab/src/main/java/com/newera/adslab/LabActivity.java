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
 private boolean ready, loaded;
 private void log(String s){ runOnUiThread(() -> status.append("\n"+s)); }
 @Override public void onCreate(Bundle b){
 super.onCreate(b);
 LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setPadding(32,48,32,32);
 status=new TextView(this); status.setText("NewEra Ads Lab | SDK 5.5.2 | App ID 211578051");
 CheckBox consent=new CheckBox(this); consent.setText("I agree to request ads from Start.io (non-personalized).");
 CheckBox test=new CheckBox(this); test.setText("Test ads (select before initialization)");
 Button init=new Button(this); init.setText("1. Initialize");
 load=new Button(this); load.setText("2. Load rewarded ad"); load.setEnabled(false);
 show=new Button(this); show.setText("3. Show loaded ad"); show.setEnabled(false);
 root.addView(consent); root.addView(test); root.addView(init); root.addView(load); root.addView(show); root.addView(status); setContentView(root);
 init.setOnClickListener(v->{ if(!consent.isChecked()){log("Consent required");return;} init.setEnabled(false); test.setEnabled(false); consent.setEnabled(false);
 StartAppSDK.setTestAdsEnabled(test.isChecked());
 StartAppSDK.setUserConsent(this,"pas",System.currentTimeMillis(),false);
 StartAppAd.disableSplash();
 StartAppSDK.initParams(getApplicationContext(),"211578051").setReturnAdsEnabled(false).setCallback(()->runOnUiThread(()->{ready=true;load.setEnabled(true);log("SDK READY | "+(test.isChecked()?"TEST":"PRODUCTION"));})).init();
 });
 load.setOnClickListener(v->{if(!ready)return;load.setEnabled(false);show.setEnabled(false);loaded=false;ad=new StartAppAd(this);log("Loading REWARDED_VIDEO");
 ad.loadAd(StartAppAd.AdMode.REWARDED_VIDEO,new AdEventListener(){
 public void onReceiveAd(Ad a){runOnUiThread(()->{loaded=true;show.setEnabled(true);log("LOAD SUCCESS");});}
 public void onFailedToReceiveAd(Ad a){runOnUiThread(()->{load.setEnabled(true);log("LOAD FAILED: "+a.getErrorMessage());});}
 });});
 show.setOnClickListener(v->{if(!loaded)return;loaded=false;show.setEnabled(false);ad.setVideoListener(()->log("VIDEO COMPLETED (diagnostic only)"));boolean ok=ad.showAd();log("SHOW: "+ok);load.setEnabled(true);});
 }
 @Override protected void onDestroy(){if(ad!=null)ad.close();super.onDestroy();}
}
