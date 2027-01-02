package in.koreatech.koin.domain.translation.service;

import static in.koreatech.koin.global.code.ApiResponseCode.TRANSLATION_SOURCE_NOT_FOUND;
import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.reactive.MockClientHttpResponse;
import org.springframework.web.reactive.function.client.WebClient;

import in.koreatech.koin.global.exception.CustomException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class D1NoticeArticleClientTest {
    private final List<URI> requests = new ArrayList<>();

    private D1NoticeArticleClient client(MockClientHttpResponse response, Duration timeout) {
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        var builder = WebClient.builder().clientConnector((method, uri, callback) -> {
            requests.add(uri);
            return Mono.just(response);
        });
        return new D1NoticeArticleClient(builder, false, timeout);
    }

    @Test
    void readsOnlyTheFixedTranslationViewAndRejectsLegacyIdsWhenOwnershipIsOff() {
        var response = new MockClientHttpResponse(HttpStatus.OK);
        response.setBody("""
            {"id":1000000000,"board_id":5,"content":"<p>공지</p>","ai_summary":{"status":"PENDING","items":[]}}
            """);
        var client = client(response, Duration.ofSeconds(4));
        assertThat(client.get(1_000_000_000).path("content").asText()).isEqualTo("<p>공지</p>");
        assertThatThrownBy(() -> client.get(999_999_999)).isInstanceOf(CustomException.class);
        assertThat(requests).containsExactly(
            URI.create("https://api.koreatech.in/v2/articles/1000000000?view=translation-source"));
    }

    @Test
    void mismatchedOrNonSchoolResponsesAreNotTranslationSources() {
        for (String body : List.of("{\"id\":1000000001,\"board_id\":5}", "{\"id\":1000000000,\"board_id\":9}")) {
            var response = new MockClientHttpResponse(HttpStatus.OK);
            response.setBody(body);
            assertThatThrownBy(() -> client(response, Duration.ofSeconds(4)).get(1_000_000_000))
                .isInstanceOfSatisfying(CustomException.class,
                    e -> assertThat(e.getErrorCode()).isEqualTo(TRANSLATION_SOURCE_NOT_FOUND));
        }
    }

    @Test
    void redirectsAndMissingNoticesAreNotRetried() {
        var redirect = new MockClientHttpResponse(HttpStatus.FOUND);
        redirect.getHeaders().setLocation(URI.create("https://example.org/"));
        assertThatThrownBy(() -> client(redirect, Duration.ofSeconds(4)).get(1_000_000_000))
            .isInstanceOf(IllegalStateException.class);
        var missing = new MockClientHttpResponse(HttpStatus.NOT_FOUND);
        assertThatThrownBy(() -> client(missing, Duration.ofSeconds(4)).get(1_000_000_000))
            .isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(TRANSLATION_SOURCE_NOT_FOUND));
        assertThat(requests).hasSize(2);
    }

    @Test
    @Timeout(5)
    void cancelsAStalledBodyAfterReceivingHeadersAndPartialJson() {
        var cancelled = new AtomicBoolean();
        var response = new MockClientHttpResponse(HttpStatus.OK);
        DataBuffer buffer = DefaultDataBufferFactory.sharedInstance.wrap(new byte[] {'{'});
        response.setBody(Flux.just(buffer).concatWith(Flux.never()).doOnCancel(() -> cancelled.set(true)));
        assertThatThrownBy(() -> client(response, Duration.ofMillis(250)).get(1_000_000_000))
            .isInstanceOf(IllegalStateException.class).hasCauseInstanceOf(TimeoutException.class);
        assertThat(cancelled).isTrue();
    }

    @Test
    void rejectsOversizedBodiesBeforeParsing() {
        var response = new MockClientHttpResponse(HttpStatus.OK);
        response.setBody(" ".repeat(1_048_577));
        assertThatThrownBy(() -> client(response, Duration.ofSeconds(4)).get(1_000_000_000))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("too large");
    }
}
