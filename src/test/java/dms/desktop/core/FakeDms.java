package dms.desktop.core;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Minimal in-memory stand-in for the DMS REST API (only what the desktop client uses),
 * served on a random local port.
 */
final class FakeDms implements AutoCloseable {

    static final String TOKEN = "dms_test-token";

    final Map<String, Long> documentsByHash = new LinkedHashMap<>();
    final Map<Long, Map<Long, String>> comments = new LinkedHashMap<>();
    final List<String> uploads = new ArrayList<>();
    final List<String> requests = new ArrayList<>();
    /** Answer uploads with 403, like the DMS does for actions a valid token may not do. */
    boolean forbidUploads;
    private final AtomicLong ids = new AtomicLong(100);
    private final HttpServer server;

    FakeDms() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    long addDocument(String sha256) {
        long id = ids.incrementAndGet();
        documentsByHash.put(sha256, id);
        comments.put(id, new LinkedHashMap<>());
        return id;
    }

    long addComment(long documentId, String text) {
        long id = ids.incrementAndGet();
        comments.get(documentId).put(id, text);
        return id;
    }

    private void handle(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();
        requests.add(method + " " + path);
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

        if (!("Bearer " + TOKEN).equals(ex.getRequestHeaders().getFirst("Authorization"))) {
            reply(ex, 401, "");
            return;
        }
        String[] p = path.split("/");
        if (method.equals("GET") && path.equals("/api/auth/me")) {
            reply(ex, 200, "{\"username\":\"tester\"}");
        } else if (method.equals("GET") && path.startsWith("/api/documents/by-hash/")) {
            Long id = documentsByHash.get(p[4]);
            reply(ex, id == null ? 404 : 200, id == null ? "" : doc(id, p[4]));
        } else if (method.equals("POST") && path.equals("/api/documents/upload") && forbidUploads) {
            reply(ex, 403, "{\"message\":\"not allowed\"}");
        } else if (method.equals("POST") && path.equals("/api/documents/upload")) {
            uploads.add(body);
            String hash = "uploaded-" + uploads.size();
            reply(ex, 201, doc(addDocument(hash), hash));
        } else if (path.startsWith("/api/comments/document/")) {
            Map<Long, String> list = comments.get(Long.parseLong(p[4]));
            if (list == null) {
                reply(ex, 404, "");
            } else if (method.equals("GET")) {
                StringBuilder json = new StringBuilder("[");
                list.forEach((id, text) -> json.append(json.length() > 1 ? "," : "").append(comment(id, text)));
                reply(ex, 200, json.append("]").toString());
            } else {
                long id = ids.incrementAndGet();
                list.put(id, body);
                reply(ex, 201, comment(id, body));
            }
        } else if (method.equals("PUT") && path.startsWith("/api/comments/")) {
            long id = Long.parseLong(p[3]);
            for (Map<Long, String> list : comments.values()) {
                if (list.containsKey(id)) {
                    list.put(id, body);
                    reply(ex, 200, comment(id, body));
                    return;
                }
            }
            reply(ex, 404, "");
        } else {
            reply(ex, 404, "");
        }
    }

    private static String doc(long id, String hash) {
        return "{\"id\":" + id + ",\"fileName\":\"a.pdf\",\"fileSize\":1,\"contentSha256\":\"" + hash + "\",\"extra\":1}";
    }

    private static String comment(long id, String text) {
        return "{\"id\":" + id + ",\"content\":" + AppDirsJson.quote(text)
                + ",\"createdAt\":\"2026-01-01T10:00:00\",\"updatedAt\":null}";
    }

    private static void reply(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            ex.getResponseBody().write(bytes);
        }
        ex.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    /** JSON string quoting via the same mapper the client uses. */
    static final class AppDirsJson {
        static String quote(String s) {
            try {
                return AppDirs.JSON.writeValueAsString(s);
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
