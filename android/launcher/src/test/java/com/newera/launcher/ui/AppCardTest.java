package com.newera.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;
import android.text.Layout;
import android.view.View;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, application = android.app.Application.class, qualifiers = "w1024dp-h320dp-mdpi")
public class AppCardTest {
    /** A card on a very low screen, where the name stands beside the icon. */
    private static TextView name(String label, int width, int height) {
        Context context = RuntimeEnvironment.getApplication();
        AppCard card = new AppCard(context, new IconCache(context), R.string.nl_card_add, R.drawable.nl_plus, () -> { }, () -> { });
        card.bind(new AppEntry(new ComponentName("example." + label.hashCode(), "Main"), label));
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        card.layout(0, 0, width, height);
        return (TextView) card.getChildAt(1);
    }

    @Test public void aLongNameOnALowScreenIsNotCut() {
        TextView name = name("Weather & Radar", 341, 128);
        Layout layout = name.getLayout();
        assertTrue(layout.getLineCount() <= 2);
        for (int line = 0; line < layout.getLineCount(); line++) assertEquals("cut in line " + line, 0, layout.getEllipsisCount(line));
        assertTrue("the name is inside the card", layout.getHeight() <= name.getHeight() && name.getTop() >= 0 && name.getBottom() <= 128);
    }

    @Test public void aShortNameKeepsItsLineAndSize() {
        TextView one = name("Maps", 341, 128), two = name("Weather & Radar", 341, 128);
        assertEquals(1, one.getLayout().getLineCount());
        assertTrue(one.getTextSize() >= two.getTextSize());
    }
}
