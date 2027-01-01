package in.koreatech.koin.domain.translation.service;

import static in.koreatech.koin.global.code.ApiResponseCode.TRANSLATION_SOURCE_NOT_FOUND;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import in.koreatech.koin.global.exception.CustomException;

/** Reads only the public D1-owned article route; the URL is never supplied by an article. */
@Component
public class D1NoticeArticleClient {
    private static final String BASE = "https://api.koreatech.in/v2/articles/";
    private static final int MAX_BYTES = 1_048_576;
    private static final java.util.Set<Integer> BOARDS = java.util.Set.of(5, 6, 7, 8, 12, 13);

    private final HttpClient http;
    private final ObjectMapper mapper;

    @Value("${notice.d1-owner:false}")
    private boolean d1Owner;

    @Autowired
    public D1NoticeArticleClient(ObjectMapper mapper) {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build(), mapper);
    }

    D1NoticeArticleClient(HttpClient http, ObjectMapper mapper) {
        this.http = http;
        this.mapper = mapper;
    }

    boolean ownsBoard(int boardId) {
        return d1Owner && BOARDS.contains(boardId);
    }

    public JsonNode get(int id) {
        if (id < 1 || (!d1Owner && id < 1_000_000_000)) {
            throw CustomException.of(TRANSLATION_SOURCE_NOT_FOUND);
        }
        var request = HttpRequest.newBuilder(URI.create(BASE + id))
            .timeout(Duration.ofSeconds(4)).GET().build();
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var body = response.body()) {
                if (response.statusCode() == 404) {
                    throw CustomException.of(TRANSLATION_SOURCE_NOT_FOUND);
                }
                if (response.statusCode() != 200) {
                    throw new IllegalStateException("D1 article source unavailable");
                }
                byte[] bytes = body.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) {
                    throw new IllegalStateException("D1 article source too large");
                }
                JsonNode article = mapper.readTree(bytes);
                if (article == null || !article.path("id").canConvertToInt() || article.path("id").intValue() != id
                    || !article.path("board_id").canConvertToInt()
                    || !BOARDS.contains(article.path("board_id").intValue())) {
                    throw CustomException.of(TRANSLATION_SOURCE_NOT_FOUND);
                }
                return article;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("D1 article source interrupted", e);
        } catch (IOException e) {
            throw new IllegalStateException("D1 article source unavailable", e);
        }
    }
}
