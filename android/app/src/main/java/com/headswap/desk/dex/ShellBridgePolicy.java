package com.headswap.desk.dex;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fixed file channel between the ADB shell (UID 2000) and this installation's private data.
 * It replaces {@code run-as}, which only works for debuggable packages, so the release APK
 * can be non-debuggable. Only the listed relative paths are reachable, and only by the shell.
 */
public final class ShellBridgePolicy {
    public static final String AUTHORITY = ManualAccessPolicy.PACKAGE + ".shellbridge";
    public static final int SHELL_UID = 2000;
    /** Virtual path: the provider answers with its own UID, like {@code run-as … id -u}. */
    public static final String UID = "uid";
    public static final String COMPUTER_STATUS = "files/computer-access-status.json";
    public static final String RECOVERY_PROOF = "no_backup/independent-recovery-proof";
    /** Read with SharedPreferences' backup rule; a missing file reads as an empty map. */
    public static final String HUD_PREFERENCES = "shared_prefs/aa.xml";
    public static final int MAX_BYTES = 64 * 1024;
    private static final Pattern PHONE_STATUS = Pattern.compile("files/phone-activation-result-[0-9a-f]{32}\\.json");
    private static final Set<String> READABLE = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        UID, PhoneActivationPolicy.REQUEST, COMPUTER_STATUS, RECOVERY_PROOF,
        DisplayHelperRendezvous.RUN_AS_PATH, HUD_PREFERENCES)));

    private ShellBridgePolicy() { }

    public static boolean readable(String path) {
        return path != null && (READABLE.contains(path) || writable(path));
    }

    /** Only the phone launcher's per-attempt result can be written or removed by the shell. */
    public static boolean writable(String path) {
        return path != null && PHONE_STATUS.matcher(path).matches();
    }

    public static String uri(String path) {
        if (!readable(path)) throw new IllegalArgumentException("Path not available to the shell");
        return "content://" + AUTHORITY + "/" + path;
    }

    private static String user(int uid) {
        if (uid < 10000 || uid % 100000 < 10000) throw new IllegalArgumentException("Invalid application UID");
        return Integer.toString(uid / 100000);
    }

    public static List<String> readArguments(int uid, String path) {
        return Collections.unmodifiableList(Arrays.asList("content", "read", "--user", user(uid), "--uri", uri(path)));
    }

    public static List<String> writeArguments(int uid, String path) {
        if (!writable(path)) throw new IllegalArgumentException("Path not writable by the shell");
        return Collections.unmodifiableList(Arrays.asList("content", "write", "--user", user(uid), "--uri", uri(path)));
    }

    public static List<String> deleteArguments(int uid, String path) {
        if (!writable(path)) throw new IllegalArgumentException("Path not writable by the shell");
        return Collections.unmodifiableList(Arrays.asList("content", "delete", "--user", user(uid), "--uri", uri(path)));
    }

    /** One shell command line for an ADB client; arguments contain no shell metacharacters. */
    public static String readCommand(int uid, String path) {
        return String.join(" ", readArguments(uid, path));
    }

    /** Relative path of a provider URI, or null when it is not one of ours. */
    public static String path(String authority, String encodedPath) {
        if (!AUTHORITY.equals(authority) || encodedPath == null || !encodedPath.startsWith("/")) return null;
        String path = encodedPath.substring(1);
        return readable(path) ? path : null;
    }
}
