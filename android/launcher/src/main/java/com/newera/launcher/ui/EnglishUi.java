package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.os.LocaleList;
import java.util.Locale;

/** English whatever the language of the phone, and the size at which the launcher draws itself. */
public final class EnglishUi {
    private EnglishUi() {}

    public static Context wrap(Context base) { return wrap(base, 1f); }

    /** @param scale 1 keeps the density of the display */
    public static Context wrap(Context base, float scale) {
        Configuration override = new Configuration();
        int density = base.getResources().getConfiguration().densityDpi;
        if (scale != 1f && density > 0) override.densityDpi = Math.round(density * scale);
        override.setLocales(new LocaleList(Locale.ENGLISH));
        override.setLayoutDirection(Locale.ENGLISH);
        return base.createConfigurationContext(override);
    }
}
