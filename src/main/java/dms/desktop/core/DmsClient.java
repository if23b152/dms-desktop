package dms.desktop.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Talks to the DMS REST API through the web UI host (nginx forwards {@code /api} to the REST server),
 * authenticated with a personal access token. All calls block – run them off the UI thread.
 */
public final class DmsClient {

    /** Upload limit of the REST server (spring.servlet.multipart.max-file-size). */
    public static final long MAX_UPLOAD_BYTES = 20L * 1024 * 1024;

    /** Longest comment the REST server accepts (CommentService.MAX_COMMENT_LENGTH). */
    public static final int MAX_COMMENT_LENGTH = 2000;

    public record Document(long id, String fileName, long fileSize, String contentSha256) {
    }

    public record User(String username) {
    }

    public record Comment(long id, String content, String createdAt, String updatedAt) {
    }

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final String TEXT = "text/plain; charset=utf-8";

    private final URI baseUrl;
    private final String token;
    private final HttpClient http;

    public DmsClient(String baseUrl, String token) {
        String url = baseUrl.strip();
        this.baseUrl = URI.create(url.endsWith("/") ? url : url + "/");
        this.token = token;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    public URI baseUrl() {
        return baseUrl;
    }

    /** Web UI page of a document. */
    public URI documentPage(long id) {
        return baseUrl.resolve("document-details.html?id=" + id);
    }

    public User currentUser() throws DmsException {
        return send(get("api/auth/me"), new TypeReference<User>() { }, false);
    }

    /** The newest own document with this content hash, or {@code null} if it is not in the DMS. */
    public Document findByHash(String contentSha256) throws DmsException {
        return send(get("api/documents/by-hash/" + URLEncoder.encode(contentSha256, StandardCharsets.UTF_8)),
                new TypeReference<Document>() { }, true);
    }

    public List<Comment> comments(long documentId) throws DmsException {
        List<Comment> list = send(get("api/comments/document/" + documentId), new TypeReference<List<Comment>>() { }, false);
        return list == null ? List.of() : list;
    }

    public Comment addComment(long documentId, String text) throws DmsException {
        Comment c = send(request("api/comments/document/" + documentId).header("Content-Type", TEXT).POST(plainText(text)).build(),
                new TypeReference<Comment>() { }, false);
        if (c == null) {
            throw new DmsException("The DMS did not return the new comment.");
        }
        return c;
    }

    /** Replaces the text of a comment; {@code null} if the comment no longer exists. */
    public Comment updateComment(long commentId, String text) throws DmsException {
        return send(request("api/comments/" + commentId).header("Content-Type", TEXT).PUT(plainText(text)).build(),
                new TypeReference<Comment>() { }, true);
    }

    public Document upload(Path pdf) throws DmsException, IOException {
        long size = Files.size(pdf);
        if (size > MAX_UPLOAD_BYTES) {
            throw new DmsException("The file is larger than the upload limit of " + MAX_UPLOAD_BYTES / 1024 / 1024 + " MB.");
        }
        String boundary = "----dms-desktop-" + UUID.randomUUID();
        String name = pdf.getFileName().toString().replace("\"", "_").replace("\r", "_").replace("\n", "_");
        byte[] head = ("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + name + "\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        HttpRequest.BodyPublisher body = HttpRequest.BodyPublishers.concat(
                HttpRequest.BodyPublishers.ofByteArray(head),
                HttpRequest.BodyPublishers.ofFile(pdf),
                HttpRequest.BodyPublishers.ofByteArray(tail));
        Document d = send(request("api/documents/upload")
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(body).build(),
                new TypeReference<Document>() { }, false);
        if (d == null) {
            throw new DmsException("The DMS did not return the uploaded document.");
        }
        return d;
    }

    private static HttpRequest.BodyPublisher plainText(String text) throws DmsException {
        if (text.length() > MAX_COMMENT_LENGTH) {
            throw new DmsException("DMS comments can have " + MAX_COMMENT_LENGTH
                    + " characters, this note has " + text.length() + ".");
        }
        return HttpRequest.BodyPublishers.ofString(text, StandardCharsets.UTF_8);
    }

    private HttpRequest get(String path) {
        return request(path).GET().build();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(baseUrl.resolve(path))
                .timeout(TIMEOUT)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json");
    }

    private <T> T send(HttpRequest request, TypeReference<T> type, boolean notFoundIsNull) throws DmsException {
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new DmsException("The DMS at " + baseUrl + " did not answer in time.", e);
        } catch (ConnectException e) {
            throw new DmsException("The DMS at " + baseUrl + " is not reachable. Is it running?", e);
        } catch (IOException e) {
            throw new DmsException("The DMS at " + baseUrl + " is not reachable: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DmsException("Cancelled.", e);
        }

        int status = response.statusCode();
        switch (status) {
            // only 401 means the token is bad – the DMS uses 403 for actions a valid token may not do
            case 401 -> throw new DmsException.Unauthorized();
            case 403 -> throw new DmsException("The DMS does not allow this for your account.");
            case 404 -> {
                if (notFoundIsNull) {
                    return null;
                }
                throw new DmsException.NotFound();
            }
            case 413 -> throw new DmsException("The file is too large for the DMS.");
            case 415 -> throw new DmsException("The DMS only accepts PDF files.");
            default -> {
                if (status < 200 || status >= 300) {
                    throw new DmsException("The DMS answered with " + status + ".");
                }
            }
        }
        if (response.body().isBlank()) {
            return null;
        }
        try {
            return AppDirs.JSON.readValue(response.body(), type);
        } catch (JsonProcessingException e) {
            // e.g. a web page: the address belongs to something else
            throw new DmsException(baseUrl + " does not look like a DMS – check the address.", e);
        }
    }
}
