package io.github.nolanbetter.burrow.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Puts newer versions from GitHub releases into the mods folder. The new jar goes next to the old one, because Windows
 * won't let go of a jar that is in use. Fabric loads the newest of the two, and {@link #tidy} then removes the older one.
 */
public final class Updates {
    private static final String ID = "burrow";
    private static final int MAX_BYTES = 32 << 20;
    private static final Pattern VERSION = Pattern.compile("(\\d{1,6})\\.(\\d{1,6})\\.(\\d{1,6})\\+(mc[\\w.]+)");

    private final URI releases;
    private final Path jar;
    private final String version;

    /**
     * @param releases the list of releases in GitHub's format
     * @param jar the jar that is running
     * @param version its version, such as 1.2.0+mc26.3
     */
    public Updates(URI releases, Path jar, String version) {
        this.releases = releases;
        this.jar = jar;
        this.version = version;
    }

    private record Asset(String version, URI url, long size, String sha256) {}

    /** @return the version that will load on the next start, or null if this is the newest one */
    public String fetch() throws IOException, InterruptedException {
        try (HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15)).build()) {
            Asset a = newest(list(http));
            if (a == null) return null;
            Path to = jar.resolveSibling(ID + "-" + a.version + ".jar");
            if (a.version.equals(versionOf(to))) return a.version;
            // Fabric only looks at files ending in .jar, so a half finished download is never loaded.
            Path part = jar.resolveSibling(to.getFileName() + ".part");
            try {
                download(http, a, part);
                if (!a.version.equals(versionOf(part))) throw new IOException("The download is not Burrow " + a.version);
                Files.move(part, to, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(part);
            }
            return a.version;
        }
    }

    private static HttpRequest.Builder get(URI url) { return HttpRequest.newBuilder(url).header("User-Agent", "Burrow").timeout(Duration.ofMinutes(2)); }

    private JsonArray list(HttpClient http) throws IOException, InterruptedException {
        HttpResponse<InputStream> r = http.send(get(releases).header("Accept", "application/vnd.github+json").build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = r.body()) {
            if (r.statusCode() != 200) throw new IOException("GitHub answered " + r.statusCode());
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
        } catch (RuntimeException e) {
            throw new IOException("GitHub sent something unexpected", e);
        }
    }

    private Asset newest(JsonArray list) throws IOException {
        Asset best = null;
        try {
            for (JsonElement e : list) {
                JsonObject release = e.getAsJsonObject();
                if (release.get("draft").getAsBoolean() || release.get("prerelease").getAsBoolean()) continue;
                for (JsonElement f : release.getAsJsonArray("assets")) {
                    JsonObject o = f.getAsJsonObject();
                    String name = o.get("name").getAsString();
                    if (!name.startsWith(ID + "-") || !name.endsWith(".jar")) continue;
                    String v = name.substring(ID.length() + 1, name.length() - 4);
                    if (!newer(v, best == null ? version : best.version)) continue;
                    String digest = o.has("digest") && !o.get("digest").isJsonNull() ? o.get("digest").getAsString() : "";
                    if (!digest.startsWith("sha256:")) throw new IOException("GitHub gave no checksum for " + name);
                    best = new Asset(v, URI.create(o.get("browser_download_url").getAsString()), o.get("size").getAsLong(), digest.substring(7));
                }
            }
        } catch (RuntimeException e) {
            throw new IOException("GitHub sent something unexpected", e);
        }
        return best;
    }

    private void download(HttpClient http, Asset a, Path to) throws IOException, InterruptedException {
        if (!releases.getScheme().equals(a.url.getScheme())) throw new IOException("Unsafe download address");
        if (a.size > MAX_BYTES) throw new IOException("The download is too big");
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        HttpResponse<InputStream> r = http.send(get(a.url).build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = new DigestInputStream(r.body(), sha)) {
            if (r.statusCode() != 200) throw new IOException("GitHub answered " + r.statusCode());
            Files.write(to, in.readNBytes(MAX_BYTES));
        }
        if (!HexFormat.of().formatHex(sha.digest()).equalsIgnoreCase(a.sha256)) throw new IOException("The download was damaged");
    }

    /** Deletes older Burrow jars next to the running one. Looks inside each jar, so other mods are never touched. */
    public List<Path> tidy() throws IOException {
        List<Path> gone = new ArrayList<>();
        List<Path> jars;
        try (Stream<Path> s = Files.list(jar.toAbsolutePath().getParent())) {
            jars = s.filter(p -> p.getFileName().toString().endsWith(".jar") && Files.isRegularFile(p)).toList();
        }
        for (Path p : jars) {
            if (Files.isSameFile(p, jar)) continue;
            String v = versionOf(p);
            if (v == null || !newer(version, v)) continue;
            Files.delete(p);
            gone.add(p);
        }
        return gone;
    }

    /** The version of a Burrow jar, or null for anything else. */
    private static String versionOf(Path file) {
        if (!Files.isRegularFile(file)) return null;
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry e = zip.getEntry("fabric.mod.json");
            if (e == null) return null;
            try (Reader r = new InputStreamReader(zip.getInputStream(e), StandardCharsets.UTF_8)) {
                JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
                return ID.equals(o.get("id").getAsString()) ? o.get("version").getAsString() : null;
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Whether a is a later version than b for the same Minecraft version. */
    static boolean newer(String a, String b) {
        Matcher x = VERSION.matcher(a), y = VERSION.matcher(b);
        if (!x.matches() || !y.matches() || !x.group(4).equals(y.group(4))) return false;
        for (int i = 1; i <= 3; i++) {
            int d = Integer.compare(Integer.parseInt(x.group(i)), Integer.parseInt(y.group(i)));
            if (d != 0) return d > 0;
        }
        return false;
    }
}
