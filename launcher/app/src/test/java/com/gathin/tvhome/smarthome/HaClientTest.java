package com.gathin.tvhome.smarthome;

import static org.junit.Assert.*;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Only localhost is contacted. Checks the HTTP boundary without a TV or Home Assistant. */
public class HaClientTest {
    private ServerSocket server;
    private Thread loop;
    private final AtomicReference<String> request = new AtomicReference<>(), auth = new AtomicReference<>(),
            body = new AtomicReference<>(), type = new AtomicReference<>();
    private final AtomicInteger count = new AtomicInteger();
    private volatile boolean redirect;

    @Before public void start() throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        loop = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    s.setSoTimeout(2000);
                    BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                    request.set(in.readLine());
                    int length = 0;
                    for (String h; (h = in.readLine()) != null && !h.isEmpty();) {
                        String lower = h.toLowerCase(java.util.Locale.ROOT);
                        if (lower.startsWith("authorization:")) auth.set(h.substring(14).trim());
                        if (lower.startsWith("content-type:")) type.set(h.substring(13).trim());
                        if (lower.startsWith("content-length:")) length = Integer.parseInt(h.substring(15).trim());
                    }
                    char[] b = new char[length];
                    for (int n = 0; n < length;) {
                        int r = in.read(b, n, length - n);
                        if (r < 0) break;
                        n += r;
                    }
                    body.set(new String(b));
                    count.incrementAndGet();
                    boolean ok = "Bearer test-only".equals(auth.get());
                    byte[] out = (ok ? "{\"entity_id\":\"light.desk\",\"state\":\"on\",\"attributes\":{}}" : "{}").getBytes(StandardCharsets.UTF_8);
                    OutputStream o = s.getOutputStream();
                    o.write(("HTTP/1.1 " + (redirect ? "302 Found" : ok ? "200 OK" : "401 Unauthorized")
                            + (redirect ? "\r\nLocation: " + base() + "/private-destination" : "")
                            + "\r\nContent-Type: application/json\r\nContent-Length: " + out.length
                            + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    o.write(out);
                    o.flush();
                } catch (Exception ignored) { }
            }
        });
        loop.start();
    }

    @After public void stop() throws Exception { server.close(); loop.join(2500); }
    private String base() { return "http://127.0.0.1:" + server.getLocalPort(); }

    @Test public void fetchesOneEntityWithAuthorization() {
        HaClient.Reply r = new HaClient(base(), "test-only").get("/api/states/light.desk");
        assertTrue(r.ok());
        assertEquals("GET /api/states/light.desk HTTP/1.1", request.get());
        assertEquals("Bearer test-only", auth.get());
        assertEquals(1, count.get());
    }

    @Test public void refusesGlobalStateAndUnexpectedPathsWithoutRequests() {
        HaClient c = new HaClient(base(), "test-only");
        assertFalse(c.get("/api/states").ok());
        assertFalse(c.get("/api/states/light.desk?all=true").ok());
        assertFalse(c.get("/api/states/../config").ok());
        assertFalse(c.post("/api/services/lock/unlock", "{}").ok());
        assertEquals(0, count.get());
    }

    @Test public void serviceBodyArrivesAsJson() {
        String json = "{\"entity_id\":\"cover.shade\"}";
        HaClient.Reply r = new HaClient(base(), "test-only").post("/api/services/cover/stop_cover", json);
        assertTrue(r.ok());
        assertEquals("POST /api/services/cover/stop_cover HTTP/1.1", request.get());
        assertEquals("application/json", type.get());
        assertEquals(json, body.get());
    }

    @Test public void cancelledClientNeverStartsAnotherRequest() {
        HaClient c = new HaClient(base(), "test-only");
        c.cancel();
        assertFalse(c.get("/api/states/light.desk").ok());
        assertFalse(c.post("/api/services/light/turn_on", "{}").ok());
        assertEquals(0, count.get());
    }

    @Test public void authorizationFailureIsPreserved() {
        assertEquals(401, new HaClient(base(), "wrong").get("/api/states/light.desk").code);
    }

    @Test public void doesNotForwardCredentialsOrCommandsThroughRedirects() {
        redirect = true;
        HaClient.Reply reply = new HaClient(base(), "test-only").post("/api/services/light/turn_on",
                "{\"entity_id\":\"light.desk\"}");
        assertEquals(302, reply.code);
        assertEquals(1, count.get());
        assertEquals("POST /api/services/light/turn_on HTTP/1.1", request.get());
    }

    @Test public void cleartextIsLimitedToLiteralPrivateAndLoopbackIpv4() {
        assertTrue(HaClient.allowedBase("http://192.168.1.50:8123"));
        assertTrue(HaClient.allowedBase("http://10.2.3.4:8123"));
        assertTrue(HaClient.allowedBase("http://172.16.0.1"));
        assertTrue(HaClient.allowedBase("http://172.31.255.254"));
        assertTrue(HaClient.allowedBase("http://127.0.0.1:8123"));
        assertFalse(HaClient.allowedBase("http://172.15.0.1"));
        assertFalse(HaClient.allowedBase("http://172.32.0.1"));
        assertFalse(HaClient.allowedBase("http://8.8.8.8"));
        assertFalse(HaClient.allowedBase("http://homeassistant.local:8123"));
        assertFalse(HaClient.allowedBase("http://192.168.1.999"));
        assertFalse(HaClient.allowedBase("http://192.168.001.050"));
        assertFalse(HaClient.allowedBase("http://user:pass@192.168.1.50"));
        assertTrue(HaClient.allowedBase("https://example.test:8123"));
    }

    @Test public void coverPositionIsAllowedAsAnExplicitServiceCall() {
        String json = "{\"entity_id\":\"cover.shade\",\"position\":50}";
        assertTrue(new HaClient(base(), "test-only").post("/api/services/cover/set_cover_position", json).ok());
        assertEquals(json, body.get());
    }

    @Test public void savedRemoteCommandIsSentOnceEvenWhenRejected() {
        String json = "{\"entity_id\":\"remote.living_room\",\"device\":\"Speaker\",\"command\":\"standby\",\"num_repeats\":1}";
        HaClient.Reply reply = new HaClient(base(), "wrong").post("/api/services/remote/send_command", json);
        assertEquals(401, reply.code);
        assertEquals(1, count.get());
        assertEquals("POST /api/services/remote/send_command HTTP/1.1", request.get());
        assertEquals(json, body.get());
    }

    @Test public void remoteCannotSendMultipleRawOrHeldPulses() {
        HaClient c = new HaClient(base(), "test-only");
        String one = "{\"entity_id\":\"remote.living_room\",\"device\":\"Speaker\",\"command\":\"standby\",\"num_repeats\":1}";
        assertFalse(c.post("/api/services/remote/send_command", one.replace("num_repeats\":1", "num_repeats\":2")).ok());
        assertFalse(c.post("/api/services/remote/send_command", one.replace("\"standby\"", "[\"standby\",\"standby\"]")).ok());
        assertFalse(c.post("/api/services/remote/send_command", one.replace("\"standby\"", "\"b64:rawcode\"")).ok());
        assertFalse(c.post("/api/services/remote/send_command", one.replace("num_repeats\":1", "num_repeats\":1,\"hold_secs\":5")).ok());
        assertFalse(c.post("/api/services/remote/turn_on", one).ok());
        assertFalse(c.post("/api/services/remote/toggle", one).ok());
        assertEquals(0, count.get());
    }

    @Test public void remoteWeatherAndSunStillUseSingleEntityEndpoints() {
        HaClient c = new HaClient(base(), "test-only");
        assertTrue(c.get("/api/states/remote.living_room").ok());
        assertEquals("GET /api/states/remote.living_room HTTP/1.1", request.get());
        assertTrue(c.get("/api/states/weather.smarthome").ok());
        assertEquals("GET /api/states/weather.smarthome HTTP/1.1", request.get());
        assertTrue(c.get("/api/states/sun.sun").ok());
        assertEquals("GET /api/states/sun.sun HTTP/1.1", request.get());
        assertEquals(3, count.get());
    }
}
