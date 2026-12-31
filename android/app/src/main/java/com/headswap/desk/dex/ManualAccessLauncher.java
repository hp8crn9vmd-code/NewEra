package com.headswap.desk.dex;

import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import androidx.annotation.Keep;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.LinkOption;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Entry point invoked by an authorized ADB shell, not an Android component or app service. */
@Keep
public final class ManualAccessLauncher {
    private static final int COMMAND_LIMIT = 16_384;
    /** NEW_TASK and RESET_TASK_IF_NEEDED: what the home screen of a phone uses for an icon. */
    private static final String LIKE_THE_ICON = "0x10200000";
    /** A process that runs answers within a second or two. One that does not is started anew in time for the whole deadline. */
    private static final long STAY_READY_MS = 12_000;
    private static final long NEW_START_READY_MS = 30_000;
    private static final String STATUS = ShellBridgePolicy.COMPUTER_STATUS;
    private static final String END = "\u0000";
    private static final String OVERFLOW = "\u0000OVERFLOW";
    private static final Pattern UID_LINE = Pattern.compile("^package:" + Pattern.quote(ManualAccessPolicy.PACKAGE) + "\\s+uid:(\\d+)\\s*$", Pattern.MULTILINE);

    private ManualAccessLauncher() { }

    public static void main(String[] args) {
        System.exit(run(args));
    }

    /** Same bounded activation used by the explicitly requested, detached phone bootstrap. */
    public static int run(String[] args) {
        return run(args, null, true);
    }

    /** Private receipt identity follows this phone bootstrap into its new app process. */
    static int runPhone(String[] args, String phoneRequestToken, boolean openApp) {
        if (!PhoneActivationPolicy.validToken(phoneRequestToken)) throw new IllegalArgumentException("Invalid phone activation request");
        return run(args, phoneRequestToken, openApp);
    }

    private static int run(String[] args, String phoneRequestToken, boolean openApp) {
        int result = 0;
        try {
            ManualAccessPolicy.Options options = ManualAccessPolicy.Options.parse(args);
            if (options.help) {
                System.out.println("NewEra ADB activation: [--audio] [--screen]\n"
                    + "Main access enables the keyboard on NewEra displays and control of the current music: pause when USB disconnects and resume the same session once CarLife is ready.\n"
                    + "On a new installation, USB audio is on and display control is off. Pass --audio for USB audio, and --screen for the panel control selected in settings.\n"
                    + "Service APIs are only available in the activated NewEra process.");
                return 0;
            }
            check(Process.myUid() == 2000, "Run the command from a regular ADB shell (UID 2000), without root.");
            check(Build.VERSION.SDK_INT >= 33, "Android 13 or newer is required.");
            // A shell-owned, non-symlink lock serializes two manual invocations. No keys or IDs are stored.
            try (FileChannel channel = FileChannel.open(Paths.get("/data/local/tmp/headswap-manual-access.lock"),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                 FileLock lock = channel.tryLock()) {
                check(lock != null, "Another manual activation is still in progress. Wait for it to finish.");
                int uid = packageUid();
                String appUid = read(8000, uid, ShellBridgePolicy.UID).trim();
                check(appUid.equals(Integer.toString(uid)), "NewEra didn't confirm its identity. Update NewEra and repeat the command.");
                if (activate(uid, options, phoneRequestToken, openApp) && openApp && !showApp())
                    System.out.println("Access enabled. Open NewEra on the phone manually.");
                System.out.println("HEADSWAP_READY\nPermissions and the current desktop service are ready.\n"
                    + (Build.VERSION.SDK_INT >= 37
                        ? "To restore automatically after USB reconnects, finish setup in NewEra → Settings → Activation. The current service being ready doesn't confirm that its restoration is ready.\n"
                        : "You can disconnect the computer and connect the phone to CarLife.\n")
                    + "Reactivation is required after a reboot, update, force stop or loss of access.");
            }
        } catch (Exception error) {
            result = 1;
            System.err.println("Activation not completed: " + safe(error.getMessage())
                + "\nNewEra was not force-stopped. Check the setting and repeat the command.");
        }
        return result;
    }

    private static int packageUid() throws Exception {
        String paths = run(5000, "pm", "path", ManualAccessPolicy.PACKAGE);
        check(paths.startsWith("package:/"), "NewEra is not installed.");
        String packages = run(5000, "cmd", "package", "list", "packages", "-U", "--user", "current", ManualAccessPolicy.PACKAGE);
        Matcher match = UID_LINE.matcher(packages);
        check(match.find(), "Couldn't verify the NewEra UID.");
        int uid = Integer.parseInt(match.group(1));
        check(!match.find() && uid >= 10000 && uid % 100000 >= 10000, "Ambiguous NewEra UID.");
        return uid;
    }

    /** Like a tap on the icon: what is open of NewEra comes to the front as it is, and nothing is put on top of it. */
    static boolean showApp() {
        closeShade();
        try {
            String opened = run(5000, "am", "start", "--user", "current", "--display", "0", "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER", "-f", LIKE_THE_ICON, "-n", ManualAccessPolicy.ACTIVITY);
            return !opened.contains("Error:") && !opened.contains("Exception");
        } catch (Exception ignored) { return false; }
    }

    private static boolean activate(int uid, ManualAccessPolicy.Options options, String phoneRequestToken, boolean openApp) throws Exception {
        JSONObject active = heartbeat(uid, null);
        if (active != null) {
            active = ensureKeyboard(uid, active);
            requireCapabilities(active, options);
            ensureIndependentDisplay(uid, active);
            System.out.println("Access is working in the current session.");
            return false;
        }
        // A known live instrumentation with a delayed heartbeat must not be replaced under an active projection.
        check(liveRecovery(uid) == null, "The active session hasn't confirmed its state yet. Repeat activation after it responds.");
        if (!options.audio && !options.screen && hudApiRequested(uid)) options = options.withHudApi();
        if (options.audio) System.out.println("Temporary USB audio route requested: music and prompts in CarLife, no microphone.");
        if (options.screen) System.out.println("Temporary panel access and system diagnostics (DUMP) requested to read the phone's screen timeout. Before turning off the panel, NewEra will open its own screen for double-tap.");
        String token = phoneRequestToken != null ? phoneRequestToken : DisplayHelperRendezvous.newToken();
        try { launchDisplayHelper(uid, token, options.screen && DelegatedPanelAccess.INSTANCE.usesShellBackend(), null); }
        catch (Exception error) {
            System.err.println("Couldn't start the keyboard service on the head unit: " + error.getClass().getSimpleName());
        }
        if (options.stay) {
            // NewEra goes on as it is. Where that does not work, Android ends it and starts it anew, as up to 0.0.64.
            try { start(uid, options, token, STAY_READY_MS, null); return true; }
            catch (NotReady refused) {
                if (!ManualAccessPolicy.newStartMayHelp(refused.answer)) throw refused;
                System.err.println("NewEra has to start anew: " + safe(refused.getMessage()));
            }
        }
        // The page is gone with the old process, so it comes back with the first sign of the new one, not after all checks.
        start(uid, options.withNewStart(), token, NEW_START_READY_MS, openApp ? ManualAccessLauncher::showApp : null);
        return true;
    }

    /** Before READY nothing was given to NewEra, so another way can be tried. */
    private static final class NotReady extends IOException {
        /** What NewEra or Android said, if anything. */
        final String answer;
        NotReady(String message, String answer) { super(message); this.answer = answer; }
    }

    private static void start(int uid, ManualAccessPolicy.Options options, String token, long readyMs, Runnable whenReady) throws Exception {
        java.lang.Process launcher = new ProcessBuilder("/system/bin/sh", "-c", ManualAccessPolicy.launchCommand(token, options))
            .redirectErrorStream(true).start();
        ArrayBlockingQueue<String> lines = new ArrayBlockingQueue<>(128);
        Thread reader = new Thread(() -> readLines(launcher.getInputStream(), lines), "headswap-manual-output");
        reader.setDaemon(true); reader.start();
        ManualAccessPolicy.ReadyOutput output = new ManualAccessPolicy.ReadyOutput();
        boolean launcherStopped = false;
        try {
            long deadline = SystemClock.elapsedRealtime() + readyMs;
            while (!output.ready) {
                long left = deadline - SystemClock.elapsedRealtime();
                String line = left > 0 ? lines.poll(left, TimeUnit.MILLISECONDS) : null;
                if (line == null) throw new NotReady("NewEra didn't confirm access within " + readyMs / 1000 + " seconds. Check the selected options in the app.", null);
                if (END.equals(line)) throw new NotReady("The launch process ended without READY.", null);
                if (OVERFLOW.equals(line)) throw new NotReady("Launch process response is too large.", null);
                output.feed(line);
                if (output.failure != null) throw new NotReady(output.failure, output.failure);
            }
            if (whenReady != null) whenReady.run();
            check(output.pid != null, "No PID for our own launch process: termination not allowed.");
            stopOwnedLauncher(output.pid, token, options);
            launcherStopped = true;
            launcher.waitFor(3, TimeUnit.SECONDS);
            // Only a heartbeat written after the launcher is gone proves that access outlives it.
            long verifyAfter = SystemClock.elapsedRealtime();
            System.out.println("Checking access after our own ADB launch finished…");
            long heartbeatDeadline = SystemClock.elapsedRealtime() + 12_000;
            while (SystemClock.elapsedRealtime() < heartbeatDeadline) {
                JSONObject status = heartbeat(uid, verifyAfter);
                if (status != null) {
                    status = ensureKeyboard(uid, status);
                    requireCapabilities(status, options);
                    ensureIndependentDisplay(uid, status);
                    return;
                }
                Thread.sleep(200);
            }
            throw new IOException("No recent access confirmation after the launch process ended.");
        } finally {
            if (!launcherStopped && output.pid != null && launcher.isAlive()) {
                try { stopOwnedLauncher(output.pid, token, options); }
                catch (Exception ignored) {
                    if (launcher.isAlive()) System.err.println("Launch process not terminated: its owner is not verified.");
                }
            }
            // Never force-stop the app, kill by process name, or destroy an unverified launcher PID.
            try { launcher.getInputStream().close(); } catch (IOException ignored) { }
        }
    }

    private static void launchDisplayHelper(int uid, String token, boolean panel, DisplayHelperRendezvous owner) throws Exception {
        String paths = run(5000, "pm", "path", ManualAccessPolicy.PACKAGE);
        String apk = null;
        for (String line : paths.split("\\r?\\n")) {
            if (line.startsWith("package:/data/app/") && line.endsWith("/base.apk")) {
                check(apk == null, "Ambiguous app path");
                apk = line.substring("package:".length());
            }
        }
        check(apk != null && new File(apk).isFile(), "Installed APK not found");
        String[] command = ShellImeSupervisor.command(uid, token, panel);
        if (owner != null) { // The first recovery worker must pin the old owner just like subsequent supervised workers.
            command = java.util.Arrays.copyOf(command, command.length + 2);
            command[command.length - 2] = Integer.toString(owner.pid);
            command[command.length - 1] = Long.toString(owner.processTicks);
        }
        ProcessBuilder helper = new ProcessBuilder(command);
        helper.environment().put("CLASSPATH", apk);
        File devNull = new File("/dev/null");
        helper.redirectInput(devNull).redirectOutput(devNull).redirectError(devNull).start();
    }

    private static boolean hudApiRequested(int uid) {
        if (Build.VERSION.SDK_INT < 36) return false;
        String user = Integer.toString(uid / 100000);
        try {
            String enabled = run(3000, "settings", "--user", user, "get", "secure", "enabled_notification_listeners").trim();
            android.content.ComponentName listener = new android.content.ComponentName(
                ManualAccessPolicy.PACKAGE, "com.headswap.desk.cluster.ClusterNavigationListener");
            boolean approved = java.util.Arrays.stream(enabled.split(":"))
                .map(android.content.ComponentName::unflattenFromString).anyMatch(listener::equals);
            if (!approved) return false;
            // SharedPreferences restores the backup first if its last write was interrupted.
            // The provider applies SharedPreferences' backup rule and returns <map/> when absent.
            byte[] prefs = ShellFiles.read(uid, ShellBridgePolicy.HUD_PREFERENCES, HudActivationPreference.MAX_BYTES);
            if (prefs == null) prefs = readCommand(5000, HudActivationPreference.MAX_BYTES, true,
                bridge(ShellBridgePolicy.readArguments(uid, ShellBridgePolicy.HUD_PREFERENCES)));
            return HudActivationPreference.enabled(prefs);
        } catch (Exception unavailable) { return false; }
    }

    private static DisplayHelperRendezvous liveRecovery(int uid) {
        try {
            String raw = read(5000, uid, DisplayHelperRendezvous.RUN_AS_PATH);
            DisplayHelperRendezvous record = DisplayHelperRendezvous.parse(raw);
            if (record == null || record.uid != uid || record.elapsed > SystemClock.elapsedRealtime()) return null;
            int boot = Integer.parseInt(run(3000, "settings", "get", "global", "boot_count").trim());
            return record.matchesOwner(uid, identity(record.pid), boot) ? record : null;
        } catch (Exception unavailable) { return null; } // Never echo the private record.
    }

    private static JSONObject ensureKeyboard(int uid, JSONObject status) throws Exception {
        if (displayAccessReady(status)) return status;
        DisplayHelperRendezvous record = liveRecovery(uid);
        check(record != null && record.matchesHeartbeat(number(status.opt("pid")), number(status.opt("elapsedRealtimeMs")),
                status.optString("helperSession")), "Couldn't confirm the active keyboard session. Update or reactivate NewEra.");
        System.out.println("Restoring the current session's keyboard…");
        long launched = SystemClock.elapsedRealtime();
        // A live helper may be waiting for the next retry on a newly registered display.
        // Only launch a replacement if its authenticated connection has actually gone.
        if (!Boolean.TRUE.equals(status.opt("displayHelper"))) launchDisplayHelper(uid, record.token, record.panel, record);
        long deadline = launched + 18_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            JSONObject current = heartbeat(uid, launched);
            if (current != null) {
                check(record.matchesHeartbeat(number(current.opt("pid")), number(current.opt("elapsedRealtimeMs")),
                        current.optString("helperSession")), "The active session changed while restoring the keyboard.");
                if (displayAccessReady(current)) {
                    DisplayHelperRendezvous live = liveRecovery(uid);
                    check(live != null && record.fingerprint().equals(live.fingerprint()), "Keyboard session already ended.");
                    return current;
                }
            }
            Thread.sleep(400);
        }
        throw new IOException("The active session didn't confirm keyboard restoration. Repeat activation.");
    }

    private static boolean displayAccessReady(JSONObject status) {
        return Boolean.TRUE.equals(status.opt("keyboardRouting")) &&
            (!Boolean.TRUE.equals(status.opt("panelNeedsHelper")) || Boolean.TRUE.equals(status.opt("displayHelper")));
    }

    private static void ensureIndependentDisplay(int uid, JSONObject status) throws Exception {
        if (Build.VERSION.SDK_INT < 37) return;
        DisplayHelperRendezvous record = liveRecovery(uid);
        check(record != null && record.matchesHeartbeat(number(status.opt("pid")), number(status.opt("elapsedRealtimeMs")),
            status.optString("helperSession")), "Couldn't verify the independent display owner. Repeat activation.");
        System.out.println("Preparing the Android 17 independent display…");
        VdmHostBootstrap.ensureReady(uid, record.pid, record.token, null);
    }

    private static void requireCapabilities(JSONObject status, ManualAccessPolicy.Options options) throws IOException {
        check(Boolean.TRUE.equals(status.opt("mediaControl")),
            "A previous activation without music control is running. End access in NewEra and activate it again. Current permissions are unchanged.");
        check(!options.audio || Boolean.TRUE.equals(status.opt("playbackAudio")),
            "Access is already running without USB audio. Turn on USB audio in NewEra, end access in the app and repeat the command with --audio.");
        if (options.screen && !Boolean.TRUE.equals(status.opt("panelControl"))) {
            check(Boolean.TRUE.equals(status.opt("panelUnsupported")),
                "Access is already running without screen control. Turn this option on in NewEra, end access in the app and repeat the command with --screen.");
            System.out.println(PhoneActivationPolicy.PANEL_UNAVAILABLE + "\n" + PhoneActivationPolicy.PANEL_MESSAGE);
        }
    }

    private static JSONObject heartbeat(int uid, Long after) {
        try {
            String raw = read(5000, uid, STATUS);
            if (raw.length() > 4096) return null;
            JSONObject status = new JSONObject(raw);
            if (number(status.opt("protocol")) != 1) return null;
            long pid = number(status.opt("pid")), elapsed = number(status.opt("elapsedRealtimeMs"));
            if (pid > Integer.MAX_VALUE || pid <= 1 || !ManualAccessPolicy.freshHeartbeat(
                    Boolean.TRUE.equals(status.opt("ready")), Boolean.TRUE.equals(status.opt("permissionsChecked")),
                    (int) pid, elapsed, SystemClock.elapsedRealtime(), after)) return null;
            ManualAccessPolicy.Identity identity = identity((int) pid);
            for (long owner : identity.uids) if (owner != uid) return null;
            if (!identity.argv.get(0).equals(ManualAccessPolicy.PACKAGE)) return null;
            return status;
        } catch (Exception ignored) { return null; }
    }

    private static long number(Object value) {
        return value instanceof Integer || value instanceof Long ? ((Number) value).longValue() : -1;
    }

    private static ManualAccessPolicy.Identity identity(int pid) throws Exception {
        check(pid > 1, "Invalid PID.");
        String path = "/proc/" + pid + "/";
        return ManualAccessPolicy.parseIdentity(pid, new String(readFile(path + "status", 16_384), StandardCharsets.UTF_8),
            readFile(path + "cmdline", 16_384), new String(readFile(path + "stat", 8192), StandardCharsets.UTF_8));
    }

    private static byte[] readFile(String path, int maximum) throws IOException {
        try (InputStream in = new FileInputStream(path)) { return boundedRead(in, maximum); }
    }

    private static void stopOwnedLauncher(int pid, String token, ManualAccessPolicy.Options options) throws Exception {
        ManualAccessPolicy.Identity owner = identity(pid);
        check(ManualAccessPolicy.ownsLauncher(owner, token, options), "UID/arguments of our own launch process don't match; termination not allowed.");
        run(5000, "/system/bin/sh", "-c", ManualAccessPolicy.guardedKillCommand(owner, token, options));
    }

    private static String[] bridge(java.util.List<String> arguments) { return arguments.toArray(new String[0]); }

    /** The code is often typed in the open shade, and NewEra would come back unseen behind it. */
    static void closeShade() {
        try { run(5000, "cmd", "statusbar", "collapse"); } catch (Exception ignored) { }
    }

    private static String read(long timeoutMs, int uid, String path) throws Exception {
        byte[] answer = ShellFiles.read(uid, path, COMMAND_LIMIT);
        return answer != null ? new String(answer, StandardCharsets.UTF_8) : run(timeoutMs, bridge(ShellBridgePolicy.readArguments(uid, path)));
    }

    private static String run(long timeoutMs, String... command) throws Exception {
        return new String(readCommand(timeoutMs, COMMAND_LIMIT, false, command), StandardCharsets.UTF_8);
    }

    private static byte[] readCommand(long timeoutMs, int limit, boolean privateOutput, String... command) throws Exception {
        java.lang.Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        final byte[][] bytes = new byte[1][];
        final Exception[] failure = new Exception[1];
        Thread reader = new Thread(() -> {
            try (InputStream input = process.getInputStream()) { bytes[0] = boundedRead(input, limit); }
            catch (Exception error) { failure[0] = error; }
        }, "headswap-manual-command");
        reader.setDaemon(true); reader.start();
        // These are only short, directly owned inspection/guard commands, never the instrumentation.
        if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            throw new IOException("Android command didn't respond in time: " + command[0]);
        }
        reader.join(1000);
        check(!reader.isAlive(), "Reading Android's response didn't finish.");
        if (failure[0] != null) throw failure[0];
        byte[] output = bytes[0] == null ? new byte[0] : bytes[0];
        if (process.exitValue() != 0) throw new IOException(privateOutput ? "Couldn't read NewEra settings."
            : "Android " + command[0] + ": " + safe(new String(output, StandardCharsets.UTF_8)));
        return output;
    }

    private static byte[] boundedRead(InputStream in, int maximum) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[2048]; int count;
        while ((count = in.read(buffer)) != -1) {
            if (out.size() + count > maximum) throw new IOException("Android's response exceeded the limit.");
            out.write(buffer, 0, count);
        }
        return out.toByteArray();
    }

    private static void readLines(InputStream in, ArrayBlockingQueue<String> target) {
        try {
            ByteArrayOutputStream line = new ByteArrayOutputStream(); int value;
            while ((value = in.read()) != -1) {
                if (value == '\n') {
                    if (!target.offer(new String(line.toByteArray(), StandardCharsets.UTF_8))) throw new IOException("Output queue full");
                    line.reset();
                } else {
                    if (line.size() >= 8192) throw new IOException("Output line too large");
                    line.write(value);
                }
            }
            if (line.size() > 0) target.offer(new String(line.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception error) { target.clear(); target.offer(OVERFLOW); }
        finally { target.offer(END); }
    }

    private static void check(boolean condition, String message) throws IOException {
        if (!condition) throw new IOException(message == null ? "Unknown activation error" : message);
    }

    private static String safe(String text) {
        if (text == null || text.isEmpty()) return "Android error";
        String clean = text.replaceAll("(?i)\\b[0-9a-f]{32,}\\b", "[hidden]")
                .replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "?").trim();
        return clean.length() > 600 ? clean.substring(clean.length() - 600) : clean;
    }
}
