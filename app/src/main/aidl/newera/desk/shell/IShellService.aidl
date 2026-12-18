package newera.desk.shell;

import android.view.MotionEvent;
import android.view.Surface;

/** Runs as the shell user through Shizuku: owns the head-unit display and delivers input to it. */
interface IShellService {
    /** Shizuku calls this transaction to stop the service. */
    void destroy() = 16777114;

    /** Creates the display on first use, otherwise moves it to the new surface and size. Returns its id. */
    int attach(in Surface surface, int width, int height, int dpi) = 1;

    /** Keeps the display and its apps, but stops rendering (paused or reconnecting). */
    void detach() = 2;

    /** Removes the display; its apps move or close as Android decides. */
    void release() = 3;

    boolean injectMotion(in MotionEvent event) = 4;

    boolean injectKey(int keyCode) = 5;

    /** Starts an activity on the display, as `am start --display` does. */
    boolean launch(String component) = 6;

    int displayId() = 7;
}
