package in.koreatech.koin.unit.infrastructure.s3.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.sun.net.httpserver.HttpServer;

import in.koreatech.koin.global.exception.custom.KoinIllegalStateException;
import in.koreatech.koin.infrastructure.s3.client.S3ClientWrapper;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class S3ClientWrapperTest {

    private S3ClientWrapper s3Client;

    @BeforeEach
    void setUp() {
        s3Client = new S3ClientWrapper(
            "test-bucket",
            "https://static.koreatech.in/articles/",
            mock(S3Presigner.Builder.class),
            mock(S3Client.class),
            Clock.systemUTC()
        );
    }

    @Test
    void 설정된_도메인과_경로에_속한_HTTPS_URL만_허용한다() {
        assertThat(s3Client.isCustomDomainUrl(
            "  https://static.koreatech.in/articles/content/notice.html?version=1#summary  "
        )).isTrue();
        assertThat(s3Client.isCustomDomainUrl(
            "https://static.koreatech.in:443/articles/content/notice.html"
        )).isTrue();
    }

    @Test
    void 다른_호스트나_포트로_향하는_URL은_허용하지_않는다() {
        List<String> disallowedUrls = List.of(
            "https://example.com/articles/content/notice.html",
            "https://static.koreatech.in.evil.com/articles/content/notice.html",
            "https://static.koreatech.in@evil.com/articles/content/notice.html",
            "https://evil.com@static.koreatech.in/articles/content/notice.html",
            "https://static.koreatech.in:8443/articles/content/notice.html",
            "http://static.koreatech.in/articles/content/notice.html"
        );

        assertThat(disallowedUrls).allSatisfy(url -> assertThat(s3Client.isCustomDomainUrl(url)).isFalse());
    }

    @Test
    void 설정된_경로를_벗어나는_URL은_허용하지_않는다() {
        List<String> disallowedUrls = List.of(
            "https://static.koreatech.in/article/content/notice.html",
            "https://static.koreatech.in/articles-malicious/content/notice.html",
            "https://static.koreatech.in/articles/../private/notice.html",
            "https://static.koreatech.in/articles/%2e%2e/private/notice.html"
        );

        assertThat(disallowedUrls).allSatisfy(url -> assertThat(s3Client.isCustomDomainUrl(url)).isFalse());
    }

    @ParameterizedTest
    @ValueSource(ints = {387_423, 1_795_623, 4 * 1024 * 1024})
    void 인라인_이미지를_포함한_대용량_게시글을_끝까지_읽는다(int size) throws IOException {
        String start = "<img src=\"data:image/png;base64,";
        String end = "\"><p>공지사항 끝</p>";
        int padding = size - (start + end).getBytes(StandardCharsets.UTF_8).length;
        String html = start + "A".repeat(padding) + end;

        assertThat(readContent(html.getBytes(StandardCharsets.UTF_8), false)).isEqualTo(html);
    }

    @Test
    void 길이를_미리_알_수_없는_본문도_허용_크기를_넘으면_거부한다() {
        byte[] oversized = new byte[4 * 1024 * 1024 + 1];

        assertThatThrownBy(() -> readContent(oversized, true))
            .isInstanceOf(KoinIllegalStateException.class)
            .hasMessageContaining("허용 크기")
            .hasMessageNotContaining("200 OK");
    }

    private String readContent(byte[] body, boolean chunked) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/content", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
                exchange.sendResponseHeaders(200, chunked ? 0 : body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            return s3Client.getContentFromUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/content");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void 리다이렉트는_본문으로_사용하지_않고_대상도_조회하지_않는다() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger redirectedRequests = new AtomicInteger();
        server.createContext("/content", exchange -> {
            exchange.getResponseHeaders().add("Location", "/target");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/target", exchange -> {
            redirectedRequests.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/content";
            assertThatThrownBy(() -> s3Client.getContentFromUrl(url))
                .isInstanceOf(KoinIllegalStateException.class)
                .hasMessageContaining("302");
            assertThat(redirectedRequests.get()).isZero();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void 허용되지_않은_URL은_HTTP_요청_전에_차단한다() {
        assertThatThrownBy(() -> s3Client.getContentFromCustomDomainUrl(
            "https://static.koreatech.in.evil.com/articles/content/notice.html"
        ))
            .isInstanceOf(KoinIllegalStateException.class)
            .hasMessage("허용되지 않은 S3 URL입니다.");
    }
}
