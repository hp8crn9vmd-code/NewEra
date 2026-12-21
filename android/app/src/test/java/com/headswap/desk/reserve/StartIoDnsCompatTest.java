package com.headswap.desk.reserve;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class StartIoDnsCompatTest {
    @Test public void onlyExactHttpsExchangeHost() {
        assertTrue(StartIoDnsCompat.matches(URI.create("https://sdk-exchange.startappservice.com/a")));
        assertTrue(StartIoDnsCompat.matches(URI.create("https://sdk-exchange.startappservice.com:443/a")));
        for (String url : new String[] {
                "http://sdk-exchange.startappservice.com",
                "https://sdk-exchange.startappservice.com:444",
                "https://sdk-exchange.startappservice.com.example.com",
                "https://example.com@ sdk-exchange.startappservice.com".replace(" ", ""),
                "https://example.com",
                "https://sdk-exchange.startappelb.com"
        }) assertFalse(url, StartIoDnsCompat.matches(URI.create(url)));
    }

    @Test public void rejectsPrivateAndReservedAddresses() throws Exception {
        for (String ip : new String[] {"0.0.0.0", "127.0.0.1", "10.0.0.1", "172.16.0.1",
                "192.168.0.1", "100.64.0.1", "169.254.1.1", "192.0.2.1",
                "198.18.0.1", "203.0.113.1", "224.1.1.1", "::1", "fd00::1", "2001:db8::1"})
            assertFalse(ip, StartIoDnsCompat.publicAddress(InetAddress.getByName(ip)));
        assertTrue(StartIoDnsCompat.publicAddress(InetAddress.getByName("8.8.8.8")));
        assertTrue(StartIoDnsCompat.publicAddress(InetAddress.getByName("2606:4700::1111")));
    }

    private static boolean request(String value) throws Exception {
        return StartIoDnsCompat.validConnect(new ByteArrayInputStream(value.getBytes(StandardCharsets.US_ASCII)));
    }
    @Test public void acceptsOnlyAllowlistedConnectAndBoundedHeaders() throws Exception {
        assertTrue(request("CONNECT sdk-exchange.startappservice.com:443 HTTP/1.1\r\nHost: sdk-exchange.startappservice.com\r\n\r\n"));
        assertFalse(request("CONNECT example.com:443 HTTP/1.1\r\n\r\n"));
        assertFalse(request("CONNECT sdk-exchange.startappservice.com:80 HTTP/1.1\r\n\r\n"));
        assertFalse(request("GET https://sdk-exchange.startappservice.com HTTP/1.1\r\n\r\n"));
        assertFalse(request("CONNECT sdk-exchange.startappservice.com:443 HTTP/1.1\r\nX: " + "x".repeat(8192) + "\r\n\r\n"));
    }
}
