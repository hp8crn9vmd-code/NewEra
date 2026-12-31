package com.newera.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.DialogInterface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.newera.launcher.core.Contrast;
import com.newera.launcher.core.Palette;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

/** The lists and questions of NewEra on a phone and on the screen of a car. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, application = android.app.Application.class, qualifiers = "w400dp-h800dp-port-mdpi")
public class SheetTest {
    private final List<String> heard = new ArrayList<>();
    private Activity activity = open();

    private static Activity open() {
        return Robolectric.buildActivity(Activity.class, null, ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle()).setup().get();
    }

    private static List<Sheet.Item> lines(int count) {
        List<Sheet.Item> lines = new ArrayList<>();
        for (int i = 0; i < count; i++) lines.add(new Sheet.Item("Line " + i, "What it means"));
        return lines;
    }

    private Sheet question() {
        return new Sheet.Builder(activity).setTitle("Forget it?").setMessage("It is asked again.").setDestructive()
                .setNegativeButton("Cancel", (d, w) -> heard.add("cancel")).setPositiveButton("Forget", (d, w) -> heard.add("forget"))
                .setOnCancelListener(d -> heard.add("away")).setOnDismissListener(d -> heard.add("gone")).show();
    }

    private static View lay(Sheet sheet, int width, int height) {
        View root = sheet.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        return root;
    }

    private static View named(View root, String name) {
        if (root.isShown() && name.contentEquals(root.getContentDescription() == null ? "" : root.getContentDescription())) return root;
        if (root instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = named(group.getChildAt(i), name);
            if (found != null) return found;
        }
        return null;
    }

    private static int bottom(View view, View root) {
        int y = view.getHeight();
        for (View at = view; at != root; at = (View) at.getParent()) y += at.getTop() - ((View) at.getParent()).getScrollY();
        return y;
    }

    @Test public void aButtonDoesItsWorkOnceAndCloses() {
        Sheet sheet = question();
        sheet.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(List.of("forget", "gone"), heard);
        assertFalse(sheet.isShowing());
    }

    @Test public void theWayOutIsACancel() {
        question().cancel();
        ShadowLooper.idleMainLooper();
        assertEquals(List.of("away", "gone"), heard);
    }

    @Test public void aTapBesideTheSheetClosesItOnlyWhereThatIsAllowed() {
        Sheet open = question();
        ((View) ((ViewGroup) open.findViewById(android.R.id.content)).getChildAt(0)).performClick();
        assertFalse(open.isShowing());
        Sheet fixed = new Sheet.Builder(activity).setTitle("Downloading").setCancelable(false).setNegativeButton("Cancel", null).show();
        ((ViewGroup) fixed.findViewById(android.R.id.content)).getChildAt(0).performClick();
        assertTrue(fixed.isShowing());
    }

    @Test public void aListHasACrossInsteadOfACancelButton() {
        Sheet sheet = new Sheet.Builder(activity).setTitle("Car screen").setChoices(lines(3), 1, (d, which) -> heard.add("line " + which))
                .setNegativeButton("Cancel", null).show();
        assertNull(sheet.getButton(DialogInterface.BUTTON_NEGATIVE));
        assertNotNull(named(lay(sheet, 400, 800), "Cancel"));
        assertEquals(3, sheet.rows().size());
        assertTrue(sheet.rows().get(1).isSelected());
        assertFalse(sheet.rows().get(0).isSelected());
        assertEquals("Line 0. What it means", sheet.rows().get(0).getContentDescription());
        sheet.rows().get(2).performClick();
        assertEquals(List.of("line 2"), heard);
        assertFalse(sheet.isShowing());
    }

    @Test public void theCrossOfAListRunsWhatCancelWouldHaveRun() {
        Sheet sheet = new Sheet.Builder(activity).setTitle("Car").setItems(lines(1), (d, w) -> { })
                .setNegativeButton("Cancel", (d, w) -> heard.add("cancel")).setOnCancelListener(d -> heard.add("away")).show();
        named(lay(sheet, 400, 800), "Cancel").performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(List.of("cancel"), heard);
        assertFalse(sheet.isShowing());
    }

    @Test public void anOpenChoiceMovesItsMark() {
        Sheet sheet = new Sheet.Builder(activity).setTitle("Colors").setChoices(lines(2), 0, (d, which) -> heard.add("line " + which)).keepOpen()
                .setPositiveButton("Save", null).show();
        sheet.rows().get(1).performClick();
        assertTrue(sheet.isShowing());
        assertTrue(sheet.rows().get(1).isSelected());
        assertFalse(sheet.rows().get(0).isSelected());
        assertEquals(List.of("line 1"), heard);
    }

    /** Everything stays on the screen, whatever its size: a low car screen, and a phone with large text. */
    @Test public void theButtonsAreNeverPushedOffTheScreen() {
        String[] screens = {"w400dp-h800dp-port-mdpi", "w360dp-h560dp-port-mdpi", "w800dp-h360dp-land-mdpi", "w640dp-h320dp-land-mdpi", "w1280dp-h720dp-land-mdpi"};
        for (String screen : screens) for (float scale : new float[]{1f, 2f}) {
            RuntimeEnvironment.setQualifiers("en-rUS-" + screen);
            RuntimeEnvironment.setFontScale(scale);
            activity = open();
            int width = activity.getResources().getConfiguration().screenWidthDp, height = activity.getResources().getConfiguration().screenHeightDp;
            Sheet sheet = new Sheet.Builder(activity).setTitle("Resolution").setMessage("The size of the car screen.").setChoices(lines(12), 3, (d, w) -> { }).keepOpen()
                    .setNegativeButton("Cancel", null).setPositiveButton("Save", null).show();
            View root = lay(sheet, width, height);
            for (int which : new int[]{DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE}) {
                View button = sheet.getButton(which);
                assertTrue(screen + " " + scale + ": " + bottom(button, root), bottom(button, root) <= height && bottom(button, root) - button.getHeight() >= 0);
                assertTrue(screen + " is large enough for a finger", button.getHeight() >= 48);
            }
        }
    }

    @Test public void aLongTextLeavesTheButtonsOnTheScreen() {
        for (String screen : new String[]{"w400dp-h800dp-port-mdpi", "w320dp-h568dp-port-mdpi", "w640dp-h320dp-land-mdpi"}) for (float scale : new float[]{1f, 2f}) {
            RuntimeEnvironment.setQualifiers("en-rUS-" + screen);
            RuntimeEnvironment.setFontScale(scale);
            activity = open();
            int width = activity.getResources().getConfiguration().screenWidthDp, height = activity.getResources().getConfiguration().screenHeightDp;
            Sheet sheet = new Sheet.Builder(activity).setTitle("Apps go on when you lock the phone").setMessage("One switch of Android changes that. ".repeat(40))
                    .setNegativeButton("Not now", null).setPositiveButton("Open settings", null).show();
            View root = lay(sheet, width, height);
            for (int which : new int[]{DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE}) {
                View button = sheet.getButton(which);
                assertTrue(screen + " " + scale + ": " + bottom(button, root), bottom(button, root) <= height && bottom(button, root) - button.getHeight() >= 0);
            }
        }
    }

    @Test public void onAWideScreenItIsACardAndOnAPhoneItReachesTheEdges() {
        Sheet phone = question();
        lay(phone, 400, 800);
        View panel = ((ViewGroup) ((ViewGroup) phone.findViewById(android.R.id.content)).getChildAt(0)).getChildAt(0);
        assertEquals(400, panel.getWidth());
        RuntimeEnvironment.setQualifiers("en-rUS-w1280dp-h720dp-land-mdpi");
        activity = open();
        Sheet car = question();
        lay(car, 1280, 720);
        panel = ((ViewGroup) ((ViewGroup) car.findViewById(android.R.id.content)).getChildAt(0)).getChildAt(0);
        assertEquals(600, panel.getWidth());
        assertEquals(340, panel.getLeft(), 1);
    }

    @Test public void theWordOnEveryButtonIsReadable() {
        Sheet sheet = question();
        int word = ((TextView) sheet.getButton(DialogInterface.BUTTON_POSITIVE)).getCurrentTextColor();
        assertTrue(Contrast.ratio(word, Palette.DANGER_FILL) >= 4.5);
        for (Palette colors : new Palette[]{Palette.DARK, Palette.NIGHT}) {
            assertTrue(Contrast.ratio(colors.onAccent(), colors.accent()) >= 4.5);
            assertTrue(Contrast.ratio(colors.text(), colors.surfaceHigh()) >= 4.5);
        }
    }
}
