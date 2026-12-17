package com.zllcy.music.library;

import com.zllcy.music.net.HttpTransport;
import com.zllcy.music.net.RequestTimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.SSLHandshakeException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebDavClientTest {

    private static final String DIRECTORY_XML = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/dav/Music/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>Music</d:displayname>
                    <d:resourcetype><d:collection/></d:resourcetype>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/Music/My%20Song.mp3</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>My Song.mp3</d:displayname>
                    <d:resourcetype/>
                    <d:getcontentlength>12345</d:getcontentlength>
                    <d:getlastmodified>Wed, 21 Oct 2015 07:28:00 GMT</d:getlastmodified>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/Music/Sub/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:resourcetype><d:collection/></d:resourcetype>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
            """;

    private static WebDavConfig config(String url, String username, String password, String root) {
        return new WebDavConfig(url, username, password, root);
    }

    /** 按顺序返回预设响应并记录收到的请求。 */
    private static final class FakeTransport implements HttpTransport {
        final List<Request> requests = new ArrayList<>();
        final List<Response> responses = new ArrayList<>();
        IOException failure;

        FakeTransport respond(int status, String body, String... headers) {
            Map<String, String> map = new LinkedHashMap<>();
            for (int i = 0; i + 1 < headers.length; i += 2) {
                map.put(headers[i], headers[i + 1]);
            }
            byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
            responses.add(new FakeResponse(status, map, bytes));
            return this;
        }

        @Override
        public Response send(Request request) throws IOException {
            requests.add(request);
            if (failure != null) {
                throw failure;
            }
            if (responses.isEmpty()) {
                throw new IllegalStateException("没有预设的假响应");
            }
            return responses.remove(0);
        }
    }

    private static final class FakeResponse implements HttpTransport.Response {
        private final int status;
        private final Map<String, String> headers;
        private final InputStream body;
        boolean closed;

        FakeResponse(int status, Map<String, String> headers, byte[] bytes) {
            this.status = status;
            this.headers = headers;
            this.body = new ByteArrayInputStream(bytes);
        }

        @Override
        public int statusCode() {
            return status;
        }

        @Override
        public String header(String name) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(name)) {
                    return entry.getValue();
                }
            }
            return null;
        }

        @Override
        public InputStream body() {
            return body;
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    @Test
    void constructorValidatesConfigAndTransport() {
        FakeTransport transport = new FakeTransport();
        assertThrows(IllegalArgumentException.class,
                () -> new WebDavClient(config("", "u", "p", ""), transport));
        assertThrows(IllegalArgumentException.class,
                () -> new WebDavClient(null, transport));
        assertThrows(IllegalArgumentException.class,
                () -> new WebDavClient(config("https://nas.example.com/dav", "u", "p", ""), null));
    }

    @Test
    void rootUriResolvesAndEncodesRootPath() {
        WebDavClient client = new WebDavClient(
                config("https://nas.example.com/dav/", "u", "p", "/Music/My Songs/中文/"),
                new FakeTransport());
        assertEquals("https://nas.example.com/dav/Music/My%20Songs/%E4%B8%AD%E6%96%87/",
                client.rootUri().toString());

        WebDavClient bare = new WebDavClient(
                config("nas.example.com/dav", "", "", ""),
                new FakeTransport());
        assertEquals("https://nas.example.com/dav/", bare.rootUri().toString());
    }

    @Test
    void testConnectionSendsPropfindWithAuthAndParsesEntries() throws Exception {
        FakeTransport transport = new FakeTransport();
        transport.respond(207, DIRECTORY_XML,
                "Content-Type", "application/xml; charset=utf-8",
                "Content-Length", String.valueOf(DIRECTORY_XML.length()));
        WebDavConfig webDavConfig = config("https://nas.example.com/dav", "demo-user", "demo-pass", "Music");
        WebDavClient client = new WebDavClient(webDavConfig, transport);

        assertEquals(2, client.testConnection());

        HttpTransport.Request request = transport.requests.get(0);
        assertEquals("PROPFIND", request.method());
        assertEquals(client.rootUri(), request.uri());
        assertTrue(request.headers().get("User-Agent").startsWith("ZLLCY-MUSIC/"));
        String expectedAuth = "Basic " + Base64.getEncoder()
                .encodeToString("demo-user:demo-pass".getBytes(StandardCharsets.UTF_8));
        assertEquals(expectedAuth, request.headers().get("Authorization"));
        assertEquals("1", request.headers().get("Depth"));
        assertTrue(request.headers().get("Content-Type").startsWith("application/xml"));
        assertTrue(new String(request.body(), StandardCharsets.UTF_8).contains("propfind"));
        assertEquals(Duration.ofMinutes(2), request.timeout());
    }

    @Test
    void listReturnsEntriesWithResolvedUrisAndMetadata() throws Exception {
        FakeTransport transport = new FakeTransport();
        transport.respond(207, DIRECTORY_XML, "Content-Type", "application/xml");
        WebDavClient client = new WebDavClient(
                config("https://nas.example.com/dav", "demo-user", "demo-pass", "Music"), transport);

        List<WebDavClient.Entry> entries = client.list(client.rootUri());

        assertEquals(2, entries.size());
        WebDavClient.Entry file = entries.get(0);
        assertEquals("My Song.mp3", file.name());
        assertFalse(file.directory());
        assertEquals(12345L, file.size());
        assertEquals(1445412480000L, file.modified());
        assertEquals("https://nas.example.com/dav/Music/My%20Song.mp3", file.uri().toString());

        WebDavClient.Entry directory = entries.get(1);
        assertEquals("Sub", directory.name());
        assertTrue(directory.directory());
        assertEquals("https://nas.example.com/dav/Music/Sub/", directory.uri().toString());
    }

    @Test
    void htmlResponseInPropfindIsReportedAsLoginPage() {
        FakeTransport transport = new FakeTransport();
        transport.respond(200, "<!DOCTYPE html><html><body>login</body></html>", "Content-Type", "text/html");
        WebDavClient client = new WebDavClient(
                config("https://nas.example.com/dav", "u", "p", ""), transport);

        IOException error = assertThrows(IOException.class, client::testConnection);
        assertTrue(error.getMessage().contains("登录页面"));
    }

    @Test
    void anonymousConnectionOmitsAuthorizationHeader() throws Exception {
        FakeTransport transport = new FakeTransport();
        transport.respond(207, DIRECTORY_XML, "Content-Type", "application/xml");
        WebDavClient client = new WebDavClient(
                config("https://nas.example.com/dav", "", "", ""), transport);

        client.list(client.rootUri());
        assertNull(transport.requests.get(0).headers().get("Authorization"));
    }

    @Test
    void downloadWritesFileAndChecksContentLength(@TempDir Path tempDir) throws Exception {
        String content = "audio-bytes";
        FakeTransport transport = new FakeTransport();
        transport.respond(200, content, "Content-Type", "audio/mpeg",
                "Content-Length", String.valueOf(content.length()));
        WebDavClient client = new WebDavClient(
                config("https://nas.example.com/dav", "u", "p", ""), transport);

        Path target = tempDir.resolve("nested").resolve("song.mp3");
        client.download(client.rootUri().resolve("song.mp3"), target, () -> false);

        assertEquals(content, Files.readString(target));
        assertEquals("GET", transport.requests.get(0).method());
    }

    @Test
    void downloadRejectsIncompleteBodyHtmlAndHttpErrors(@TempDir Path tempDir) {
        WebDavConfig webDavConfig = config("https://nas.example.com/dav", "u", "p", "");

        FakeTransport incomplete = new FakeTransport();
        incomplete.respond(200, "abc", "Content-Length", "10");
        IOException shortError = assertThrows(IOException.class, () -> new WebDavClient(webDavConfig, incomplete)
                .download(new WebDavClient(webDavConfig, incomplete).rootUri().resolve("a.mp3"),
                        tempDir.resolve("short.mp3"), () -> false));
        assertTrue(shortError.getMessage().contains("下载不完整"));

        FakeTransport html = new FakeTransport();
        html.respond(200, "<html></html>", "Content-Type", "text/html; charset=utf-8");
        IOException htmlError = assertThrows(IOException.class, () -> new WebDavClient(webDavConfig, html)
                .download(new WebDavClient(webDavConfig, html).rootUri().resolve("a.mp3"),
                        tempDir.resolve("html.mp3"), () -> false));
        assertTrue(htmlError.getMessage().contains("网页而不是音频"));

        FakeTransport unauthorized = new FakeTransport();
        unauthorized.respond(401, "");
        IOException authError = assertThrows(IOException.class, () -> new WebDavClient(webDavConfig, unauthorized)
                .download(new WebDavClient(webDavConfig, unauthorized).rootUri().resolve("a.mp3"),
                        tempDir.resolve("auth.mp3"), () -> false));
        assertEquals("WebDAV 用户名或密码不正确", authError.getMessage());
    }

    @Test
    void downloadPrefixUsesRangeAndStopsAtRequestedLength(@TempDir Path tempDir) throws Exception {
        FakeTransport transport = new FakeTransport();
        transport.respond(200, "0123456789", "Content-Type", "audio/mpeg");
        WebDavClient client = new WebDavClient(
                config("https://nas.example.com/dav", "u", "p", ""), transport);

        Path target = tempDir.resolve("prefix.bin");
        long downloaded = client.downloadPrefix(client.rootUri().resolve("song.mp3"), target, 4, () -> false);

        assertEquals(4, downloaded);
        assertEquals("0123", Files.readString(target));
        assertEquals("bytes=0-3", transport.requests.get(0).headers().get("Range"));
    }

    @Test
    void downloadPrefixHandlesRangeNotSatisfiable(@TempDir Path tempDir) throws Exception {
        FakeTransport transport = new FakeTransport();
        transport.respond(416, "");
        WebDavClient client = new WebDavClient(
                config("https://nas.example.com/dav", "u", "p", ""), transport);

        Path target = tempDir.resolve("empty.bin");
        assertEquals(0, client.downloadPrefix(client.rootUri().resolve("empty.mp3"), target, 128, () -> false));
        assertTrue(Files.isRegularFile(target));
        assertEquals(0, Files.size(target));
    }

    @Test
    void transportTimeoutAndTlsFailuresAreMappedToFriendlyMessages() {
        WebDavConfig webDavConfig = config("https://nas.example.com/dav", "u", "p", "");

        FakeTransport timeout = new FakeTransport();
        timeout.failure = new RequestTimeoutException("connect timeout");
        IOException timeoutError = assertThrows(IOException.class,
                () -> new WebDavClient(webDavConfig, timeout).testConnection());
        assertEquals("连接 WebDAV 超时", timeoutError.getMessage());

        FakeTransport tls = new FakeTransport();
        SSLHandshakeException certificateFailure = new SSLHandshakeException("handshake failed");
        certificateFailure.initCause(new CertificateException("untrusted"));
        tls.failure = certificateFailure;
        IOException certError = assertThrows(IOException.class,
                () -> new WebDavClient(webDavConfig, tls).testConnection());
        assertTrue(certError.getMessage().contains("证书校验失败"));

        FakeTransport genericTls = new FakeTransport();
        genericTls.failure = new SSLHandshakeException("protocol mismatch");
        IOException handshakeError = assertThrows(IOException.class,
                () -> new WebDavClient(webDavConfig, genericTls).testConnection());
        assertTrue(handshakeError.getMessage().contains("HTTPS 握手失败"));
    }
}
