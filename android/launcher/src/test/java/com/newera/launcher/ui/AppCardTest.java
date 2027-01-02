package com.newera.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;
import android.text.Layout;
import android.view.View;
import android.widget.TextView;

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
        AppCard card = new AppCard(context, new IconCache(context), () -> { }, () -> { });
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

    @Test public void tallAndCompactCardsKeepTheNameInsideTheTarget() {
        for (int width : new int[]{120, 155, 280, 410}) {
            for (int height : new int[]{76, 110, 180, 285}) {
                TextView title = name("Weather & Radar", width, height);
                assertTrue("title has room at " + width + " x " + height, title.getHeight() > 0);
                assertTrue(title.getLeft() >= 0 && title.getRight() <= width);
                assertTrue(title.getTop() >= 0 && title.getBottom() <= height);
                assertTrue(title.getLayout().getHeight() <= title.getHeight());
            }
        }
    }

    @Test public void everyCardShowsItsIconAndNoWordIsBroken() {
        for (int[] size : new int[][]{{141, 53}, {155, 76}, {245, 115}, {341, 190}, {216, 375}, {155, 180}, {104, 124}}) {
            TextView title = name("WhatsApp", size[0], size[1]);
            View icon = ((AppCard) title.getParent()).getChildAt(0);
            String card = size[0] + " x " + size[1];
            assertTrue("icon on " + card + ": " + icon.getWidth(), icon.getWidth() >= Math.min(size[0], size[1]) * 3 / 7);
            assertEquals(card, 1, title.getLayout().getLineCount());
            assertEquals("cut on " + card, 0, title.getLayout().getEllipsisCount(0));
            assertFalse("the name covers the icon on " + card, title.getLeft() < icon.getRight() && title.getTop() < icon.getBottom());
        }
    }

    @Test public void iconsOfARowStandOnOneLine() {
        TextView one = name("Maps", 216, 375), two = name("Weather & Radar", 216, 375);
        assertEquals(2, two.getLayout().getLineCount());
        assertEquals(((AppCard) one.getParent()).getChildAt(0).getTop(), ((AppCard) two.getParent()).getChildAt(0).getTop());
    }

    @Test public void aShortNameKeepsItsLineAndSize() {
        TextView one = name("Maps", 341, 128), two = name("Weather & Radar", 341, 128);
        assertEquals(1, one.getLayout().getLineCount());
        assertTrue(one.getTextSize() >= two.getTextSize());
    }
}
