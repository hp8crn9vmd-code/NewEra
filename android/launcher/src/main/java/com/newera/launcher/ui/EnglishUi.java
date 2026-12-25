package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.os.LocaleList;
import java.util.Locale;

/** Override only locale and direction; inherit the host display, density and other configuration. */
public final class EnglishUi {
    private EnglishUi() {}

    public static Context wrap(Context base) {
        Configuration override = new Configuration();
        override.setLocales(new LocaleList(Locale.ENGLISH));
        override.setLayoutDirection(Locale.ENGLISH);
        return base.createConfigurationContext(override);
    }
}
