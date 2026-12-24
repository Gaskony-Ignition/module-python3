package com.gaskony.python3.gateway;

import com.inductiveautomation.ignition.common.gson.JsonObject;
import com.inductiveautomation.ignition.common.gson.JsonParser;
import com.inductiveautomation.ignition.common.gson.stream.JsonReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.zip.GZIPInputStream;

/**
 * Package search against PyPI using only the interfaces PyPI supports for programs.
 *
 * <p>PyPI has no search API: {@code pypi.org/search} is a web page that answers a plain HTTP client
 * with a bot challenge, so the module's earlier HTML scrape returned nothing. What PyPI does support
 * is the Simple API (PEP 691), which lists every project name, and the JSON API for one project.
 * So: the name list is downloaded once (about 10 MB compressed), kept as a text file next to the
 * module's data and refreshed weekly; a query is matched against it line by line, so nothing large
 * stays in memory; the best matches are then described through the JSON API.</p>
 */
class PyPISearch {

    private static final Logger logger = LoggerFactory.getLogger(PyPISearch.class);
    private static final Duration MAX_AGE = Duration.ofDays(7);
    private static final int ENRICH = 10;

    private final String baseUrl;
    private final Path namesFile;
    private final HttpClient client;

    PyPISearch(String baseUrl, Path namesFile) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.namesFile = namesFile;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
    }

    /** PEP 503 normalisation: lower case, runs of - _ . become one dash. */
    static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[-_.]+", "-");
    }

    /** Best matches first: the exact name, then names that start with the query, then names that contain it. */
    List<JsonObject> search(String query, int limit) throws IOException {
        String q = normalize(query.trim());
        if (q.isEmpty()) {
            return List.of();
        }
        ensureNames();
        List<String> exact = new ArrayList<>();
        List<String> prefix = new ArrayList<>();
        List<String> contains = new ArrayList<>();
        try (BufferedReader r = Files.newBufferedReader(namesFile, StandardCharsets.UTF_8)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.equals(q)) {
                    exact.add(line);
                } else if (line.startsWith(q)) {
                    prefix.add(line);
                } else if (line.contains(q)) {
                    contains.add(line);
                }
            }
        }
        Comparator<String> shortFirst = Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder());
        prefix.sort(shortFirst);
        contains.sort(shortFirst);
        List<String> names = new ArrayList<>(exact);
        names.addAll(prefix);
        names.addAll(contains);
        if (names.size() > limit) {
            names = new ArrayList<>(names.subList(0, limit));
        }

        // Describe the first few through the JSON API in parallel; the rest are listed by name.
        List<CompletableFuture<JsonObject>> described = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i);
            described.add(i < ENRICH
                    ? CompletableFuture.supplyAsync(() -> describe(n))
                    : CompletableFuture.completedFuture(null));
        }
        List<JsonObject> out = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            JsonObject d = described.get(i).join();
            if (d == null) {
                d = new JsonObject();
                d.addProperty("name", names.get(i));
                d.addProperty("version", "");
                d.addProperty("summary", "");
            }
            out.add(d);
        }
        return out;
    }

    private JsonObject describe(String name) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/pypi/" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "/json"))
                    .timeout(Duration.ofSeconds(10)).header("Accept", "application/json")
                    .header("User-Agent", "IgnitionPython3Module").GET().build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                return null;
            }
            JsonObject info = JsonParser.parseString(resp.body()).getAsJsonObject().getAsJsonObject("info");
            JsonObject o = new JsonObject();
            o.addProperty("name", info.get("name").getAsString());
            o.addProperty("version", info.has("version") && !info.get("version").isJsonNull() ? info.get("version").getAsString() : "");
            o.addProperty("summary", info.has("summary") && !info.get("summary").isJsonNull() ? info.get("summary").getAsString() : "");
            return o;
        } catch (Exception e) {
            logger.debug("PyPI lookup failed for {}: {}", name, e.getMessage());
            return null;
        }
    }

    /** Thrown on the first search, while the project list is still being downloaded in the background. */
    static class IndexBuildingException extends IOException {
        IndexBuildingException() {
            super("PyPI's project list is being downloaded for the first time (about 10 MB); search again in a minute.");
        }
    }

    private volatile boolean refreshing;

    /**
     * Make sure there is a project-name list. The download runs on its own thread, never on the request thread:
     * with no list yet the search says so and the next one works; with a stale list the old one is used while a new one downloads.
     */
    private void ensureNames() throws IOException {
        boolean exists = Files.exists(namesFile);
        boolean fresh = exists
                && Duration.between(Files.getLastModifiedTime(namesFile).toInstant(), java.time.Instant.now()).compareTo(MAX_AGE) < 0;
        if (fresh) {
            return;
        }
        synchronized (this) {
            if (!refreshing) {
                refreshing = true;
                Thread t = new Thread(() -> {
                    try {
                        downloadNames();
                    } catch (Exception e) {
                        logger.warn("Could not download the PyPI project list: {}", e.getMessage());
                    } finally {
                        refreshing = false;
                    }
                }, "Python3-PyPI-Index");
                t.setDaemon(true);
                t.start();
            }
        }
        if (!exists) {
            throw new IndexBuildingException();
        }
    }

    private void downloadNames() throws IOException, InterruptedException {
        logger.info("Downloading the PyPI project list for package search");
        Files.createDirectories(namesFile.getParent());
        HttpRequest req = HttpRequest.newBuilder().uri(URI.create(baseUrl + "/simple/"))
                .timeout(Duration.ofMinutes(3))
                .header("Accept", "application/vnd.pypi.simple.v1+json")
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", "IgnitionPython3Module").GET().build();
        HttpResponse<InputStream> resp = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) {
            resp.body().close();
            throw new IOException("PyPI answered " + resp.statusCode() + " for its project list");
        }
        Path tmp = Files.createTempFile(namesFile.getParent(), "pypi-names", ".tmp");
        try (InputStream raw = resp.body();
             InputStream in = "gzip".equalsIgnoreCase(resp.headers().firstValue("Content-Encoding").orElse(""))
                     ? new GZIPInputStream(raw) : raw;
             JsonReader reader = new JsonReader(new InputStreamReader(in, StandardCharsets.UTF_8));
             BufferedWriter w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            reader.beginObject();
            while (reader.hasNext()) {
                if (!"projects".equals(reader.nextName())) {
                    reader.skipValue();
                    continue;
                }
                reader.beginArray();
                while (reader.hasNext()) {
                    reader.beginObject();
                    while (reader.hasNext()) {
                        if ("name".equals(reader.nextName())) {
                            w.write(normalize(reader.nextString()));
                            w.newLine();
                        } else {
                            reader.skipValue();
                        }
                    }
                    reader.endObject();
                }
                reader.endArray();
            }
            reader.endObject();
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(tmp);
            throw new IOException("Could not read PyPI's project list: " + e.getMessage(), e);
        }
        Files.move(tmp, namesFile, StandardCopyOption.REPLACE_EXISTING);
    }
}
