package com.headswap.desk.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.Button;
import com.headswap.desk.BuildConfig;
import com.headswap.desk.dex.DexSetupActivity;

/** Uses the actual Drive Reserve buttons without depending on System UI accessibility. */
public final class StartIoPlaybackProbe extends Instrumentation {
    @Override public void onCreate(Bundle options) {
        super.onCreate(options);
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            if (BuildConfig.RESERVE_PRODUCTION_ADS ||
                    !(Build.HARDWARE.equals("ranchu") || Build.HARDWARE.equals("goldfish"))) {
                throw new IllegalStateException("Requires test ads on an isolated emulator");
            }
            Context app = getTargetContext();
            SharedPreferences ledger = app.getSharedPreferences("drive_reserve_test_only", Context.MODE_PRIVATE);
            if (ledger.contains("seconds")) throw new IllegalStateException("Test ledger was already populated");
            app.startActivity(new Intent(app, DexSetupActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(DexSetupActivity.EXTRA_RETURN_TO_SETUP, true));
            press("Recharge Reserve +12h", 150_000, result, "recharge_pressed");
            press("I am parked", 75_000, result, "parked_confirmed");
            press("Allow reward videos", 75_000, result, "test_consent_confirmed");

            long deadline = SystemClock.elapsedRealtime() + 190_000;
            while (SystemClock.elapsedRealtime() < deadline) {
                long seconds = ledger.getLong("seconds", 0);
                if (seconds == 43_200) {
                    result.putLong("test_credit_seconds", seconds);
                    code = Activity.RESULT_OK;
                    break;
                }
                if (find("Ad diagnostics", false)) {
                    result.putString("outcome", "Drive Reserve reported an ad error");
                    break;
                }
                SystemClock.sleep(500);
            }
            if (code != Activity.RESULT_OK && !result.containsKey("outcome")) {
                result.putString("outcome", "No completed-video reward was recorded");
            }
        } catch (IllegalStateException stopped) {
            result.putString("outcome", stopped.getMessage());
        } finally {
            finish(code, result);
        }
    }

    private void press(String label, long timeout, Bundle result, String marker) {
        long deadline = SystemClock.elapsedRealtime() + timeout;
        do {
            if (find(label, true)) {
                result.putBoolean(marker, true);
                return;
            }
            SystemClock.sleep(500);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new IllegalStateException("No focused enabled button for " + label);
    }

    private boolean find(String label, boolean click) {
        boolean[] found = {false};
        runOnMainSync(() -> {
            for (View root : WindowInspector.getGlobalWindowViews()) {
                if (!root.hasWindowFocus()) continue;
                Button button = findButton(root, label);
                if (button == null) continue;
                if (click) {
                    button.requestRectangleOnScreen(new Rect(0, 0, button.getWidth(), button.getHeight()), true);
                    found[0] = button.performClick();
                } else {
                    found[0] = true;
                }
                return;
            }
        });
        return found[0];
    }

    private Button findButton(View view, String label) {
        if (!view.isShown()) return null;
        if (view instanceof Button && view.isEnabled() && label.equalsIgnoreCase(((Button) view).getText().toString())) {
            return (Button) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                Button match = findButton(group.getChildAt(index), label);
                if (match != null) return match;
            }
        }
        return null;
    }
}
