package com.headswap.desk.dex;

import android.content.AttributionSource;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The files of {@link ShellBridgePolicy}, asked for by a process of the ADB shell without a process of its own for each.
 * Android's {@code content} command starts a whole runtime every time, and an activation asks about a dozen times.
 * Null means that this Android cannot be asked in this way: the caller then uses the command as before.
 */
final class ShellFiles {
    private static final long TIMEOUT_MS = 5_000;
    private static final String TAG = "newera-shell-files";
    private interface Work<T> { T with(Object provider) throws Exception; }

    private ShellFiles() { }

    /** The answer of NewEra. An {@link IOException} is an answer too: there is no such file, or it may not be read. */
    static byte[] read(int uid, String path, int limit) throws IOException {
        Uri uri = Uri.parse(ShellBridgePolicy.uri(path));
        return within(uid, provider -> {
            try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(open(provider, uri, "r"))) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[2048];
                int count;
                while ((count = input.read(buffer)) >= 0) {
                    if (out.size() + count > limit) throw new IOException("Oversized response");
                    out.write(buffer, 0, count);
                }
                return out.toByteArray();
            }
        });
    }

    static boolean write(int uid, String path, byte[] data) throws IOException {
        if (!ShellBridgePolicy.writable(path)) throw new IllegalArgumentException("Path not writable by the shell");
        Uri uri = Uri.parse(ShellBridgePolicy.uri(path));
        return Boolean.TRUE.equals(within(uid, provider -> {
            try (OutputStream output = new ParcelFileDescriptor.AutoCloseOutputStream(open(provider, uri, "w"))) { output.write(data); }
            return true;
        }));
    }

    static boolean delete(int uid, String path) throws IOException {
        if (!ShellBridgePolicy.writable(path)) throw new IllegalArgumentException("Path not writable by the shell");
        Uri uri = Uri.parse(ShellBridgePolicy.uri(path));
        return Boolean.TRUE.equals(within(uid, provider -> {
            Class.forName("android.content.IContentProvider").getMethod("delete", AttributionSource.class, Uri.class, Bundle.class)
                .invoke(provider, shell(), uri, null);
            return true;
        }));
    }

    private static ParcelFileDescriptor open(Object provider, Uri uri, String mode) throws Exception {
        Object file = Class.forName("android.content.IContentProvider").getMethod("openFile", AttributionSource.class, Uri.class,
            String.class, Class.forName("android.os.ICancellationSignal")).invoke(provider, shell(), uri, mode, null);
        if (file == null) throw new FileNotFoundException("Not available");
        return (ParcelFileDescriptor) file;
    }

    private static AttributionSource shell() {
        return new AttributionSource.Builder(Process.myUid()).setPackageName("com.android.shell").build();
    }

    private static <T> T within(int uid, Work<T> work) throws IOException {
        FutureTask<T> task = new FutureTask<>(() -> ask(uid, work));
        Thread thread = new Thread(task, TAG);
        thread.setDaemon(true);
        thread.start();
        try { return task.get(TIMEOUT_MS, TimeUnit.MILLISECONDS); }
        catch (InterruptedException stopped) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted");
        } catch (TimeoutException silent) { task.cancel(true); return null; }
        catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            while (cause instanceof InvocationTargetException && cause.getCause() != null) cause = cause.getCause();
            if (isAnswer(cause)) throw new IOException("NewEra refused the file");
            return null;
        }
    }

    /** What NewEra itself says about a file is final. Anything else speaks only about this way of asking. */
    static boolean isAnswer(Throwable failure) { return failure instanceof IOException || failure instanceof SecurityException; }

    private static <T> T ask(int uid, Work<T> work) throws Exception {
        IBinder activity = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "activity");
        Object manager = Class.forName("android.app.IActivityManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, activity);
        int user = uid / 100000;
        IBinder token = new Binder(); // Android lets NewEra go by itself if this process dies in between.
        Object holder = manager.getClass().getMethod("getContentProviderExternal", String.class, int.class, IBinder.class, String.class)
            .invoke(manager, ShellBridgePolicy.AUTHORITY, user, token, TAG);
        if (holder == null) throw new IllegalStateException("Provider unavailable");
        try {
            ProviderInfo info = (ProviderInfo) holder.getClass().getField("info").get(holder);
            if (!ManualAccessPolicy.PACKAGE.equals(info.packageName) || info.applicationInfo.uid != uid) throw new SecurityException("Foreign provider");
            return work.with(holder.getClass().getField("provider").get(holder));
        } finally {
            try {
                manager.getClass().getMethod("removeContentProviderExternalAsUser", String.class, IBinder.class, int.class)
                    .invoke(manager, ShellBridgePolicy.AUTHORITY, token, user);
            } catch (ReflectiveOperationException ignored) { }
        }
    }
}
