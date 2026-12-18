package com.newera.desk.dex;
import com.newera.desk.dex.IVdmDesktopSession;
/** Private authenticated app-to-shell broker. No arbitrary shell execution. */
interface IVdmDesktopHost {
    int protocol();
    int hostPid();
    IVdmDesktopSession openSession(IBinder producerLifetime, int producerPid);
    boolean ownsDisplay(int displayId);
    void shutdown();
}
