package com.headswap.desk.dex;

import android.view.InputEvent;
import android.view.KeyEvent;
import com.headswap.desk.dex.IVdmDesktopSession;

/** Private capability passed only to HeadSwap's non-exported producer service. */
interface IDelegatedInputGateway {
    void registerParent(int displayId, IBinder token, int width, int height);
    void registerChild(int parentId, int displayId, IBinder token, int width, int height);
    void resizeDisplay(int displayId, IBinder token, int width, int height);
    void unregisterDisplay(int displayId, IBinder token);
    void injectInput(int displayId, IBinder token, in InputEvent event, int actionButton);
    int childTaskState(int displayId, IBinder token, String packageName);
    void setPhonePanelOff(int parentId, IBinder token, boolean off);
    void registerFullscreenChild(int parentId, int displayId, IBinder token, int width, int height);
    /** Only the IME visibility bit on a registered child: -1 unknown, 0 hidden, 1 shown. */
    int childImeVisibility(int displayId, IBinder token);
    /** Protocol 18: one authenticated native display family for this producer generation. */
    IVdmDesktopSession openVdmSession(IBinder producerLifetime, IBinder parentToken);
    /** Protocol 20: ends the app in front on a registered child. Its package, or null if nothing was closed. */
    @nullable String closeChildApp(int displayId, IBinder token);
    /** Protocol 21: the task in front on a registered child, see FrontTask. Empty if there is none, null if unknown. */
    @nullable String[] childFront(int displayId, IBinder token);
    /** Protocol 22: kinds and places of the text fields on a registered child, see ScreenField. null if unknown. */
    @nullable int[] childFields(int displayId, IBinder token);
    /** Protocol 25: a key for a registered child. True when the app in front there has dealt with it. */
    boolean injectKeyAndWait(int displayId, IBinder token, in KeyEvent key);
    /** Protocol 26: the keyboard on a registered child, see CarKeyboard. null if unknown. */
    @nullable int[] childKeyboard(int displayId, IBinder token);
}
