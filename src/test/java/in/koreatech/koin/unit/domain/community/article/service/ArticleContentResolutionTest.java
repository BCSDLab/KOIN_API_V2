package in.koreatech.koin.unit.domain.community.article.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import in.koreatech.koin.domain.community.article.model.Article;
import in.koreatech.koin.domain.community.article.model.Board;
import in.koreatech.koin.domain.community.article.repository.ArticleRepository;
import in.koreatech.koin.domain.community.article.repository.redis.ArticleHitUserRepository;
import in.koreatech.koin.domain.community.article.service.ArticleContentResolver;
import in.koreatech.koin.domain.community.article.service.ArticleService;
import in.koreatech.koin.domain.community.article.service.summary.ArticleAiSummaryService;
import in.koreatech.koin.domain.community.article.service.summary.ArticleSummaryIcon;
import in.koreatech.koin.domain.community.article.service.summary.ArticleSummaryView;
import in.koreatech.koin.domain.translation.model.TranslationResource;
import in.koreatech.koin.domain.translation.model.TranslationType;
import in.koreatech.koin.domain.translation.service.TranslationSourceReader;
import in.koreatech.koin.infrastructure.s3.client.S3ClientWrapper;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@ExtendWith(MockitoExtension.class)
class ArticleContentResolutionTest {

    private static final String LEGACY_URL =
        "https://static.koreatech.in/articles/content/board_5/3fc20e2891b54f75acfe642582b7a5e0.txt";
    private static final String HTML = "<p>장학금 신청 안내</p>";

    private final List<String> requests = new ArrayList<>();
    private final S3ClientWrapper stage = client("https://stage-static.koreatech.in/uploads/");
    @Spy ArticleContentResolver resolver = new ArticleContentResolver(stage);
    @Mock ArticleRepository articleRepository;
    @Mock ArticleHitUserRepository hitUserRepository;
    @Mock ArticleAiSummaryService summaryService;
    @InjectMocks ArticleService articleService;
    @InjectMocks TranslationSourceReader translations;

    @Test
    void 게시글_22396의_상세와_번역은_같은_HTML과_원문_버전을_사용한다() {
        Article article = mock(Article.class);
        Board board = mock(Board.class);
        when(articleRepository.getById(22396)).thenReturn(article);
        when(article.getBoard()).thenReturn(board);
        when(board.getId()).thenReturn(5);
        when(article.getContent()).thenReturn(LEGACY_URL);
        var summary = ArticleSummaryView.success(List.of(ArticleSummaryIcon.NOTICE.getEmoji() + " 장학금 안내"));
        when(summaryService.prependSummaryIfReady(article, HTML)).thenReturn("요약" + HTML);
        when(summaryService.getSummary(article, HTML)).thenReturn(summary);
        when(summaryService.readReadySummary(article, HTML)).thenReturn(summary);

        var v1 = articleService.getArticle(null, 22396, "127.0.0.1");
        var v2 = articleService.getArticleV2(null, 22396, "127.0.0.1");
        var body = translations.load(TranslationResource.article(TranslationType.ARTICLE_CONTENT, 22396), null);
        var translatedSummary = translations.load(TranslationResource.article(TranslationType.ARTICLE_SUMMARY, 22396), null);

        assertThat(v1.content()).isEqualTo("요약" + HTML);
        assertThat(v2.content()).isEqualTo(HTML);
        assertThat(body.texts()).containsEntry("text_0", "장학금 신청 안내");
        assertThat(body.version()).isEqualTo(v1.translationSourceVersion()).isEqualTo(v2.getTranslationSourceVersion());
        assertThat(translatedSummary.texts()).containsEntry("item_0", "장학금 안내");
        assertThat(translatedSummary.version()).isEqualTo(v2.aiSummary().getTranslationSourceVersion());
        assertThat(requests).containsExactly(LEGACY_URL, LEGACY_URL, LEGACY_URL, LEGACY_URL);
        assertThat(stage.isCustomDomainUrl(LEGACY_URL)).isFalse();
    }

    @Test
    void R2_환경에서도_다른_게시판의_이전_본문과_설정된_경로를_읽는다() {
        var r2 = new ArticleContentResolver(client("https://cdn.example.org/koin/"));
        String legacy = "https://static.koreatech.in/articles/content/board_123/Notice_2-A.txt";
        String configured = "https://cdn.example.org/koin/notices/index.html?v=1";
        assertThat(r2.resolve("  " + legacy + "\n")).isEqualTo(HTML);
        assertThat(r2.resolve("  " + configured + "  ")).isEqualTo(HTML);
        assertThat(requests).containsExactly(legacy, configured);
    }

    @Test
    void 공개와_비공개_공지_R2_본문만_조회하고_첨부와_잘못된_주소는_요청하지_않는다() {
        String host = "https://koin-notice-batch.bcsdlab.workers.dev";
        String path = "/articles/content/board_6/" + "b".repeat(64) + ".txt";
        String stageUrl = host.replace("batch.", "batch-stage.") + path;
        assertThat(resolver.resolve(host + path)).isEqualTo(HTML);
        assertThat(resolver.resolve(stageUrl)).isEqualTo(HTML);
        for (String board : List.of("8", "12", "13")) {
            String privatePath = path.replace("board_6", "board_" + board);
            assertThat(resolver.resolve(host + privatePath)).isEqualTo(HTML);
        }
        for (String other : List.of(host + path + "?debug", host + path.replace("board_6", "board_9"),
            host + path.replace("content", "attachments"), host + ".example.com" + path,
            host + path.replace("bb", "b"), host + "/runs/1/5.json", host + "/../" + path)) {
            assertThat(resolver.resolve(other)).isEqualTo(other);
        }
        assertThat(requests).containsExactly(host + path, stageUrl, host + path.replace("board_6", "board_8"),
            host + path.replace("board_6", "board_12"), host + path.replace("board_6", "board_13"));
    }

    @Test
    void 같은_호스트에서_설정된_경로_제한을_우회하지_않는다() {
        var restricted = new ArticleContentResolver(client("https://static.koreatech.in/uploads/"));
        assertThat(restricted.resolve(LEGACY_URL)).isEqualTo(LEGACY_URL);
        assertThat(requests).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
        "  ", "  <p>본문</p>  ", LEGACY_URL + " 공지", "<a href='" + LEGACY_URL + "'>공지</a>",
        "https://stage-static.koreatech.in/other/notice.txt",
        "http://static.koreatech.in/articles/content/board_5/a.txt",
        "https://static.koreatech.in.evil.org/articles/content/board_5/a.txt",
        "https://other.koreatech.in/articles/content/board_5/a.txt",
        "https://static.koreatech.in@evil.org/articles/content/board_5/a.txt",
        "https://evil.org@static.koreatech.in/articles/content/board_5/a.txt",
        "https://static.koreatech.in:8443/articles/content/board_5/a.txt",
        "https://static.koreatech.in:443/articles/content/board_5/a.txt",
        "https://static.koreatech.in/articles/attachments/board_5/a.txt",
        "https://static.koreatech.in/articles/content/board_x/a.txt",
        "https://static.koreatech.in/articles/content/board_5/.txt",
        "https://static.koreatech.in/articles/content/board_5/a.html",
        "https://static.koreatech.in/articles/content/board_5/sub/a.txt",
        "https://static.koreatech.in/articles/content/board_5/../board_6/a.txt",
        "https://static.koreatech.in/articles/content/board_5/%2e%2e%2fa.txt",
        "https://static.koreatech.in/articles/content/board_5/a\\b.txt",
        LEGACY_URL + "?download=1", LEGACY_URL + "#fragment", LEGACY_URL + "/extra.txt"
    })
    void 일반_본문과_허용되지_않은_URL은_요청하지_않고_그대로_둔다(String content) {
        assertThat(resolver.resolve(content)).isEqualTo(content);
        assertThat(requests).isEmpty();
    }

    private S3ClientWrapper client(String prefix) {
        var client = new S3ClientWrapper("test", prefix, mock(S3Presigner.Builder.class), mock(S3Client.class),
            Clock.systemUTC());
        WebClient http = WebClient.builder().exchangeFunction(request -> {
            requests.add(request.url().toString());
            return Mono.just(ClientResponse.create(HttpStatus.OK).body(HTML).build());
        }).build();
        ReflectionTestUtils.setField(client, "webClient", http);
        return client;
    }
}
