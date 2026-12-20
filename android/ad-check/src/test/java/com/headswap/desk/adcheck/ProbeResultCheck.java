package com.headswap.desk.adcheck;
import java.net.InetAddress;
public final class ProbeResultCheck {
    public static void main(String[] args) throws Exception {
        require(ProbeResult.dns(new InetAddress[]{InetAddress.getByName("127.0.0.1")}).startsWith("LOCAL_ONLY"));
        require(ProbeResult.dns(new InetAddress[]{InetAddress.getByName("0.0.0.0")}).startsWith("LOCAL_ONLY"));
        require(ProbeResult.dns(new InetAddress[]{InetAddress.getByName("fc00::1")}).startsWith("LOCAL_ONLY"));
        require(ProbeResult.dns(new InetAddress[]{InetAddress.getByName("192.168.1.1"), InetAddress.getByName("8.8.8.8")}).startsWith("MIXED"));
        require(ProbeResult.dns(new InetAddress[]{InetAddress.getByName("8.8.8.8")}).startsWith("RESOLVED"));
        require(ProbeResult.sdkError(null).equals("UNSPECIFIED"));
        require(ProbeResult.sdkError("GET https://example.com/?status=401&secret=ID").equals("REQUEST_ERROR"));
        require(ProbeResult.sdkError("GET https://example.com/ HTTP 403").contains("403"));
        require(!ProbeResult.sdkError("device-token=abc123 GET https://example.com/abc123").contains("abc123"));
        System.out.println("9/9 result privacy and classification checks passed");
    }
    static void require(boolean pass) { if (!pass) throw new AssertionError(); }
}
