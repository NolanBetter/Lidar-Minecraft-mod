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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs the updater against a small web server that answers like GitHub. */
class UpdatesTest {
    @TempDir Path mods;
    private HttpServer web;
    private final List<String> releases = new ArrayList<>();
    private int downloads, paths;

    @BeforeEach
    void start() throws IOException {
        web = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        web.createContext("/releases", e -> {
            byte[] b = ("[" + String.join(",", releases) + "]").getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(200, b.length);
            try (var out = e.getResponseBody()) { out.write(b); }
        });
        web.start();
        put("burrow-1.1.0+mc26.3.jar", jar("burrow", "1.1.0+mc26.3"));
    }

    @AfterEach
    void stop() { web.stop(0); }

    private String url(String path) { return "http://127.0.0.1:" + web.getAddress().getPort() + path; }

    private static byte[] jar(String id, String version) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("fabric.mod.json"));
            zip.write(("{\"id\":\"" + id + "\",\"version\":\"" + version + "\"}").getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    private void put(String name, byte[] data) throws IOException { Files.write(mods.resolve(name), data); }

    private void release(String name, byte[] data, String sha, boolean draft) {
        String path = "/file" + paths++;
        web.createContext(path, e -> {
            downloads++;
            e.sendResponseHeaders(200, data.length);
            try (var out = e.getResponseBody()) { out.write(data); }
        });
        releases.add("{\"draft\":" + draft + ",\"prerelease\":false,\"assets\":[{\"name\":\"" + name + "\",\"size\":" + data.length
                + ",\"digest\":" + (sha == null ? "null" : "\"sha256:" + sha + "\"") + ",\"browser_download_url\":\"" + url(path) + "\"}]}");
    }

    private void release(String version) throws Exception {
        byte[] j = jar("burrow", version);
        release("burrow-" + version + ".jar", j, sha(j), false);
    }

    private static String sha(byte[] b) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); }

    private Updates running(String version) { return new Updates(URI.create(url("/releases")), mods.resolve("burrow-" + version + ".jar"), version); }

    private List<String> files() throws IOException {
        try (Stream<Path> s = Files.list(mods)) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void getsTheNewestVersionAndCleansUpAfterTheRestart() throws Exception {
        release("1.2.0+mc26.3");
        release("1.10.0+mc26.3");
        release("1.9.0+mc26.3");
        release("1.0.0+mc26.3");
        assertEquals("1.10.0+mc26.3", running("1.1.0+mc26.3").fetch());
        assertEquals(List.of("burrow-1.1.0+mc26.3.jar", "burrow-1.10.0+mc26.3.jar"), files());
        assertEquals("1.10.0+mc26.3", running("1.1.0+mc26.3").fetch());
        assertEquals(1, downloads, "should not download it again");
        // Before the restart the older one is still running, so nothing may go.
        assertTrue(running("1.1.0+mc26.3").tidy().isEmpty());
        put("sodium.jar", jar("sodium", "0.1.0+mc26.3"));
        put("burrow-notes.jar", "not a jar".getBytes(StandardCharsets.UTF_8));
        put("renamed.jar", jar("burrow", "1.0.0+mc26.3"));
        assertEquals(2, running("1.10.0+mc26.3").tidy().size());
        assertEquals(List.of("burrow-1.10.0+mc26.3.jar", "burrow-notes.jar", "sodium.jar"), files());
        assertNull(running("1.10.0+mc26.3").fetch());
    }

    @Test
    void ignoresWhatDoesNotFit() throws Exception {
        release("1.1.0+mc26.3");
        release("2.0.0+mc26.4");
        byte[] j = jar("burrow", "3.0.0+mc26.3");
        release("burrow-3.0.0+mc26.3.jar", j, sha(j), true);
        release("notes.txt", j, sha(j), false);
        release("burrow-../../evil.jar", j, sha(j), false);
        assertNull(running("1.1.0+mc26.3").fetch());
        assertEquals(List.of("burrow-1.1.0+mc26.3.jar"), files());
    }

    @Test
    void refusesBadDownloads() throws Exception {
        byte[] good = jar("burrow", "1.2.0+mc26.3"), other = jar("sodium", "1.2.0+mc26.3");
        release("burrow-1.2.0+mc26.3.jar", good, "00", false);
        assertThrows(IOException.class, () -> running("1.1.0+mc26.3").fetch());
        releases.clear();
        release("burrow-1.2.0+mc26.3.jar", good, null, false);
        assertThrows(IOException.class, () -> running("1.1.0+mc26.3").fetch());
        releases.clear();
        release("burrow-1.2.0+mc26.3.jar", other, sha(other), false);
        assertThrows(IOException.class, () -> running("1.1.0+mc26.3").fetch());
        assertEquals(List.of("burrow-1.1.0+mc26.3.jar"), files());
        web.stop(0); // no connection
        assertThrows(IOException.class, () -> running("1.1.0+mc26.3").fetch());
    }

    @Test
    void comparesVersions() {
        assertTrue(Updates.newer("1.10.0+mc26.3", "1.9.9+mc26.3"));
        assertFalse(Updates.newer("1.1.0+mc26.3", "1.1.0+mc26.3"));
        assertFalse(Updates.newer("1.2.0+mc26.4", "1.1.0+mc26.3"));
        assertFalse(Updates.newer("${version}", "1.1.0+mc26.3"));
    }
}
