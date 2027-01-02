package com.newera.launcher.apps;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.LocaleList;
import android.os.SystemClock;
import android.text.TextUtils;

import com.newera.launcher.core.CatalogLabelCache;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * App names in English whatever the language of the phone, as the author of each app wrote them, or in the language of the
 * phone for a name that is spoken. An app without a name in that language keeps the one it has. One object serves one scan,
 * on a worker thread.
 */
public final class EnglishLabels {
    private final Context context;
    private final PackageManager pm;
    private final Map<String, Resources> resources = new HashMap<>();
    private final Configuration language = new Configuration();
    private final LabelScan scan;

    public EnglishLabels(Context context) { this(context, null); }

    /** Only names read from resources are remembered in the cache: opening those of a hundred apps again takes a while. */
    public EnglishLabels(Context context, CatalogLabelCache labels) { this(context, labels, new LocaleList(Locale.ENGLISH)); }

    /** The same names in other languages, the first one first. */
    public EnglishLabels(Context context, CatalogLabelCache labels, LocaleList languages) {
        this.context = context;
        pm = context.getPackageManager();
        language.setLocales(languages);
        language.setLayoutDirection(languages.isEmpty() ? Locale.ENGLISH : languages.get(0));
        scan = new LabelScan(context, pm, labels, languages);
    }

    /** The name under an icon. */
    public String of(ResolveInfo match) {
        CharSequence label = label(match);
        return label == null ? match.activityInfo.packageName : label.toString();
    }

    /** The name of the app itself. */
    public String of(ApplicationInfo app) {
        CharSequence label = app.nonLocalizedLabel != null ? app.nonLocalizedLabel : text(app, app.packageName, app.labelRes);
        return (TextUtils.isEmpty(label) ? app.loadLabel(pm) : label).toString();
    }

    /** Prefer the app author's English label resource; preserve literal and unavailable labels. */
    private CharSequence label(ResolveInfo match) {
        ActivityInfo info = match.activityInfo;
        if (match.nonLocalizedLabel != null) return match.nonLocalizedLabel;
        CharSequence label = text(info.applicationInfo,
                match.resolvePackageName != null ? match.resolvePackageName : info.packageName, match.labelRes);
        if (!TextUtils.isEmpty(label)) return label;
        if (info.nonLocalizedLabel != null) return info.nonLocalizedLabel;
        label = text(info.applicationInfo, info.packageName, info.labelRes);
        if (!TextUtils.isEmpty(label)) return label;
        if (info.applicationInfo.nonLocalizedLabel != null) return info.applicationInfo.nonLocalizedLabel;
        label = text(info.applicationInfo, info.packageName, info.applicationInfo.labelRes);
        return !TextUtils.isEmpty(label) ? label : match.loadLabel(pm);
    }

    private CharSequence text(ApplicationInfo owner, String packageName, int id) {
        if (id == 0 || packageName == null) return null;
        CatalogLabelCache.Key key=scan.key(owner,packageName,id);
        String remembered=scan.get(key);
        if(remembered!=null)return remembered;
        try {
            Resources loaded = resources.get(packageName);
            if (loaded == null) {
                // API 31+: localized resources without creating two Context objects per package.
                // Preserve a narrow fallback for vendor implementations lacking the public overload.
                try {
                    ApplicationInfo app = packageName.equals(owner.packageName) ? owner :
                            pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0));
                    loaded = pm.getResourcesForApplication(app, new Configuration(language));
                } catch (UnsupportedOperationException unavailable) {
                    loaded = context.createPackageContext(packageName, 0).createConfigurationContext(language).getResources();
                }
                resources.put(packageName, loaded);
            }
            CharSequence value=loaded.getText(id);
            if(value!=null)scan.put(key,value.toString());
            return value;
        } catch (PackageManager.NameNotFoundException | Resources.NotFoundException | SecurityException unavailable) {
            return null;
        }
    }

    /** Per-scan package metadata; no long-lived package or Resources references. */
    private static final class LabelScan {
        private final PackageManager pm;
        private final CatalogLabelCache cache;
        private final long generation;
        private final String configuration;
        private final Map<String,PackageInfo> packages=new HashMap<>();
        LabelScan(Context context,PackageManager pm,CatalogLabelCache cache,LocaleList languages){
            this.pm=pm;this.cache=cache;
            generation=cache==null?-1:cache.generation();
            // What a name can depend on. The whole configuration also has the count of its changes, which no connection repeats.
            Configuration phone=Resources.getSystem().getConfiguration();
            configuration=languages.toLanguageTags()+"|"+phone.getLocales().toLanguageTags()+"|"+phone.mcc+"|"+phone.mnc+"|"+
                    context.getResources().getConfiguration().uiMode;
        }
        CatalogLabelCache.Key key(ApplicationInfo owner,String pkg,int id){
            // Cross-package resolve labels may have different overlay/ownership semantics.
            if(cache==null||!pkg.equals(owner.packageName))return null;
            if(!packages.containsKey(pkg)){
                PackageInfo info=null;
                try{info=pm.getPackageInfo(pkg,PackageManager.PackageInfoFlags.of(0));}
                catch(PackageManager.NameNotFoundException|SecurityException unavailable){}
                packages.put(pkg,info);
            }
            PackageInfo info=packages.get(pkg);
            if(info==null||info.applicationInfo==null||info.lastUpdateTime<=0)return null;
            ApplicationInfo current=info.applicationInfo;
            String paths=paths(owner);
            if(!paths.equals(paths(current)))return null;
            return new CatalogLabelCache.Key(pkg,info.getLongVersionCode(),info.lastUpdateTime,paths,id,configuration);
        }
        private static String paths(ApplicationInfo info){
            return info.sourceDir+"|"+info.publicSourceDir+"|"+
                    java.util.Arrays.toString(info.splitSourceDirs)+"|"+java.util.Arrays.toString(info.splitPublicSourceDirs);
        }
        String get(CatalogLabelCache.Key key){return cache==null?null:cache.get(key,generation,SystemClock.elapsedRealtime());}
        void put(CatalogLabelCache.Key key,String text){if(cache!=null)cache.put(key,text,generation,SystemClock.elapsedRealtime());}
    }
}
