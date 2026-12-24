package com.gaskony.python3.gateway;

import com.inductiveautomation.ignition.common.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** PyPI search against a local stand-in for the Simple API (PEP 691) and the JSON API. */
class PyPISearchTest {

    private HttpServer server;
    private final AtomicInteger simpleHits = new AtomicInteger();
    @TempDir Path dir;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/simple/", ex -> {
            simpleHits.incrementAndGet();
            String json = "{\"meta\":{\"api-version\":\"1.0\"},\"projects\":[{\"name\":\"Requests\"},{\"name\":\"requests_oauthlib\"},"
                    + "{\"name\":\"python-requests-x\"},{\"name\":\"numpy\"}]}";
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
                gz.write(json.getBytes(StandardCharsets.UTF_8));
            }
            ex.getResponseHeaders().add("Content-Encoding", "gzip");
            ex.sendResponseHeaders(200, bos.size());
            ex.getResponseBody().write(bos.toByteArray());
            ex.close();
        });
        server.createContext("/pypi/", ex -> {
            String name = ex.getRequestURI().getPath().split("/")[2];
            byte[] body = ("{\"info\":{\"name\":\"" + name + "\",\"version\":\"1.2.3\",\"summary\":\"about " + name + "\"}}")
                    .getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    /** Searches, waiting out the first-use download that runs on its own thread. */
    private List<JsonObject> find(PyPISearch s, String q, int n) throws Exception {
        for (int i = 0; i < 100; i++) {
            try {
                return s.search(q, n);
            } catch (PyPISearch.IndexBuildingException e) {
                Thread.sleep(100);
            }
        }
        throw new AssertionError("the index never became ready");
    }

    private PyPISearch search() {
        return new PyPISearch("http://127.0.0.1:" + server.getAddress().getPort(), dir.resolve("names.txt"));
    }

    @Test
    void exactNameFirstThenPrefixThenContains() throws Exception {
        List<JsonObject> r = find(search(), "requests", 10);
        assertThat(r).extracting(o -> o.get("name").getAsString())
            .containsExactly("requests", "requests-oauthlib", "python-requests-x");
        assertThat(r.get(0).get("version").getAsString()).isEqualTo("1.2.3");
        assertThat(r.get(0).get("summary").getAsString()).isEqualTo("about requests");
    }

    @Test
    void normalisesNamesAndFindsNothingForAnUnknownQuery() throws Exception {
        assertThat(PyPISearch.normalize("Foo_Bar.baz")).isEqualTo("foo-bar-baz");
        assertThat(find(search(), "zzz-nothing", 10)).isEmpty();
        assertThat(search().search("   ", 10)).isEmpty();
        assertThat(search().search("", 10)).isEmpty();
    }

    @Test
    void theFirstSearchDoesNotWaitForTheDownload() {
        PyPISearch s = search();
        org.junit.jupiter.api.Assertions.assertThrows(PyPISearch.IndexBuildingException.class, () -> s.search("numpy", 5));
    }

    @Test
    void theNameListIsDownloadedOnceAndKept() throws Exception {
        PyPISearch s = search();
        find(s, "numpy", 5);
        find(s, "requests", 5);
        assertThat(simpleHits.get()).isEqualTo(1);
        assertThat(Files.readAllLines(dir.resolve("names.txt"))).contains("numpy", "requests");
    }
}
