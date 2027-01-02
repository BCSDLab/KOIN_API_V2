package in.koreatech.koin.domain.translation.service;

import static in.koreatech.koin.global.code.ApiResponseCode.TRANSLATION_SOURCE_NOT_FOUND;

import java.time.Duration;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import com.fasterxml.jackson.databind.JsonNode;

import in.koreatech.koin.domain.community.article.model.SchoolNotice;
import in.koreatech.koin.global.exception.CustomException;
import io.netty.channel.ChannelOption;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

@Component
public class D1NoticeArticleClient {
    private static final String SOURCE_URL = "https://api.koreatech.in/v2/articles/{id}?view=translation-source";
    private static final int MAX_BYTES = 1_048_576;

    private final WebClient http;
    private final boolean d1Owner;
    private final Duration timeout;

    @Autowired
    public D1NoticeArticleClient(@Value("${notice.d1-owner:false}") boolean d1Owner) {
        this(WebClient.builder().clientConnector(new ReactorClientHttpConnector(HttpClient.create()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 2_000).followRedirect(false))), d1Owner, Duration.ofSeconds(4));
    }

    D1NoticeArticleClient(WebClient.Builder builder, boolean d1Owner, Duration timeout) {
        this.http = builder.codecs(configurer -> configurer.defaultCodecs().maxInMemorySize(MAX_BYTES)).build();
        this.d1Owner = d1Owner;
        this.timeout = timeout;
    }

    boolean ownsBoard(int boardId) {
        return d1Owner && SchoolNotice.BOARD_IDS.contains(boardId);
    }

    public JsonNode get(int id) {
        if (id < 1 || (!d1Owner && id < SchoolNotice.FIRST_D1_ID)) {
            throw CustomException.of(TRANSLATION_SOURCE_NOT_FOUND);
        }
        JsonNode article = http.get().uri(SOURCE_URL, id)
            .exchangeToMono(response -> {
                if (response.statusCode() == HttpStatus.NOT_FOUND) {
                    return Mono.error(CustomException.of(TRANSLATION_SOURCE_NOT_FOUND));
                }
                if (response.statusCode() != HttpStatus.OK) {
                    return Mono.error(new IllegalStateException("D1 article source unavailable"));
                }
                return response.bodyToMono(JsonNode.class);
            })
            .timeout(timeout)
            .onErrorMap(TimeoutException.class, e -> new IllegalStateException("D1 article source timed out", e))
            .onErrorMap(DataBufferLimitException.class, e -> new IllegalStateException("D1 article source too large", e))
            .block();
        if (article == null || !article.path("id").canConvertToInt() || !article.path("id").isIntegralNumber()
            || article.path("id").intValue() != id || !article.path("board_id").canConvertToInt()
            || !article.path("board_id").isIntegralNumber()
            || !SchoolNotice.BOARD_IDS.contains(article.path("board_id").intValue())) {
            throw CustomException.of(TRANSLATION_SOURCE_NOT_FOUND);
        }
        return article;
    }
}
