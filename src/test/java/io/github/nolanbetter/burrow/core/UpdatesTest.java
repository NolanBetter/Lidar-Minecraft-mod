package io.github.nolanbetter.burrow.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs the updater against a small web server that stands in for GitHub. */
class UpdatesTest {
    private static final String OLD = "1.1.0+mc26.3";

    @TempDir Path mods;
    private HttpServer web;
    private final Map<String, byte[]> published = new HashMap<>();
    private int downloads;

    @BeforeEach
    void start() throws IOException {
        web = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        web.createContext("/", e -> {
            byte[] b = published.get(e.getRequestURI().getPath());
            if (b != null && e.getRequestURI().getPath().endsWith(".jar")) downloads++;
            e.sendResponseHeaders(b == null ? 404 : 200, b == null ? -1 : b.length);
            try (var out = e.getResponseBody()) { if (b != null) out.write(b); }
        });
        web.start();
        put("burrow-" + OLD + ".jar", jar("burrow", OLD));
    }

    @AfterEach
    void stop() { web.stop(0); }

    private static byte[] jar(String id, String version) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("fabric.mod.json"));
            zip.write(("{\"id\":\"" + id + "\",\"version\":\"" + version + "\"}").getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    private void put(String name, byte[] data) throws IOException { Files.write(mods.resolve(name), data); }

    private void publish(String version, byte[] data, String sha) {
        published.put("/dist/mc26.3.json", ("{ \"version\": \"" + version + "\", \"sha256\": \"" + sha + "\" }").getBytes(StandardCharsets.UTF_8));
        published.put("/dist/burrow-" + version + ".jar", data);
    }

    private void publish(String version) throws Exception {
        byte[] j = jar("burrow", version);
        publish(version, j, sha(j));
    }

    private static String sha(byte[] b) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); }

    private Updates running(String version) {
        return new Updates(URI.create("http://127.0.0.1:" + web.getAddress().getPort() + "/dist/"), mods.resolve("burrow-" + version + ".jar"), version);
    }

    private List<String> files() throws IOException {
        try (Stream<Path> s = Files.list(mods)) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void getsTheNewVersionAndCleansUpAfterTheRestart() throws Exception {
        publish("1.10.0+mc26.3");
        assertEquals("1.10.0+mc26.3", running(OLD).fetch());
        assertEquals(List.of("burrow-1.1.0+mc26.3.jar", "burrow-1.10.0+mc26.3.jar"), files());
        assertEquals("1.10.0+mc26.3", running(OLD).fetch());
        assertEquals(1, downloads, "should not download it again");
        // Before the restart the older one is still running, so nothing may go.
        assertTrue(running(OLD).tidy().isEmpty());
        put("sodium.jar", jar("sodium", "0.1.0+mc26.3"));
        put("burrow-notes.jar", "not a jar".getBytes(StandardCharsets.UTF_8));
        put("renamed.jar", jar("burrow", "1.0.0+mc26.3"));
        assertEquals(2, running("1.10.0+mc26.3").tidy().size());
        assertEquals(List.of("burrow-1.10.0+mc26.3.jar", "burrow-notes.jar", "sodium.jar"), files());
        assertNull(running("1.10.0+mc26.3").fetch());
    }

    @Test
    void ignoresWhatIsNotNewer() throws Exception {
        for (String v : List.of(OLD, "1.0.9+mc26.3", "2.0.0+mc26.4")) {
            publish(v);
            assertNull(running(OLD).fetch(), v);
        }
        assertEquals(List.of("burrow-1.1.0+mc26.3.jar"), files());
    }

    @Test
    void refusesBadDownloads() throws Exception {
        byte[] good = jar("burrow", "1.2.0+mc26.3"), other = jar("sodium", "1.2.0+mc26.3");
        publish("1.2.0+mc26.3", good, "00");
        assertThrows(IOException.class, () -> running(OLD).fetch(), "wrong checksum");
        publish("1.2.0+mc26.3", other, sha(other));
        assertThrows(IOException.class, () -> running(OLD).fetch(), "another mod");
        publish("../../evil", good, sha(good));
        assertThrows(IOException.class, () -> running(OLD).fetch(), "a version that is really a path");
        published.put("/dist/mc26.3.json", "<html>".getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> running(OLD).fetch(), "not json");
        published.clear();
        assertThrows(IOException.class, () -> running(OLD).fetch(), "nothing there");
        URI gone = URI.create("http://127.0.0.1:" + web.getAddress().getPort() + "/dist/");
        web.stop(0);
        assertThrows(IOException.class, () -> new Updates(gone, mods.resolve("burrow-" + OLD + ".jar"), OLD).fetch(), "no connection");
        assertEquals(List.of("burrow-1.1.0+mc26.3.jar"), files());
    }

    @Test
    void comparesVersions() {
        assertTrue(Updates.newer("1.10.0+mc26.3", "1.9.9+mc26.3"));
        assertFalse(Updates.newer("1.1.0+mc26.3", "1.1.0+mc26.3"));
        assertFalse(Updates.newer("1.2.0+mc26.4", "1.1.0+mc26.3"));
        assertFalse(Updates.newer("${version}", "1.1.0+mc26.3"));
    }
}
