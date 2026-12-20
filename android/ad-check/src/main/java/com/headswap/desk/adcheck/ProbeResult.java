package com.headswap.desk.adcheck;
import java.net.InetAddress;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ProbeResult {
    static final String HOST = "sdk-exchange.startappservice.com";

    static String dns(InetAddress[] answers) {
        if (answers.length == 0) return "NO_ANSWERS";
        int local = 0;
        for (InetAddress ip : answers) {
            byte[] b = ip.getAddress();
            boolean uniqueLocalV6 = b.length == 16 && (b[0] & 0xfe) == 0xfc;
            if (ip.isAnyLocalAddress() || ip.isLoopbackAddress() || ip.isLinkLocalAddress()
                    || ip.isSiteLocalAddress() || ip.isMulticastAddress() || uniqueLocalV6) local++;
        }
        return local == answers.length ? "LOCAL_ONLY (possible filter; no IPs recorded)"
            : local > 0 ? "MIXED (no IPs recorded)" : "RESOLVED (no IPs recorded)";
    }

    // Never expose raw SDK URLs, device identifiers, tokens, or response bodies.
    static String sdkError(String message) {
        if (message == null || message.isBlank()) return "UNSPECIFIED";
        String sanitized = message.replaceAll("(?i)https?://[^\\s]+", "[url]");
        String lower = sanitized.toLowerCase(Locale.ROOT);
        String kind = lower.contains("no fill") || lower.contains("no ads") ? "NO_FILL_HINT"
            : lower.contains("unknownhost") || lower.contains("unknown host") ? "DNS_HINT"
            : lower.contains("ssl") || lower.contains("tls") || lower.contains("certificate") ? "TLS_HINT"
            : lower.contains("timeout") || lower.contains("timed out") ? "TIMEOUT_HINT"
            : lower.contains("get ") ? "REQUEST_ERROR" : "OTHER";
        Matcher code = Pattern.compile("(?i)\\b(?:http(?:/\\d(?:\\.\\d)?)?\\s+|status(?:\\s+code)?[\\s:=]+)([1-5]\\d\\d)\\b").matcher(sanitized);
        return kind + (code.find() ? " | reported status " + code.group(1) : "");
    }
}
