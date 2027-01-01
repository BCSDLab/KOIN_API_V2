package in.koreatech.koin.unit.domain.community.article.service.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import in.koreatech.koin.domain.community.article.service.summary.ArticleAiSummaryProperties;
import in.koreatech.koin.domain.community.article.service.summary.ArticleAttachmentSeed;
import in.koreatech.koin.domain.community.article.service.summary.ArticleDocumentParseClient;
import in.koreatech.koin.domain.community.article.service.summary.ArticleSummaryExternalApiException;
import in.koreatech.koin.domain.community.article.service.summary.ArticleSummarySource;
import in.koreatech.koin.domain.community.article.service.summary.ArticleSummarySourceReader;
import in.koreatech.koin.domain.community.article.service.summary.ArticleSummarySourceSeed;
import in.koreatech.koin.domain.community.article.service.summary.DocumentParseRequest;
import in.koreatech.koin.infrastructure.s3.client.S3ClientWrapper;

class ArticleSummarySourceReaderTest {

    @Test
    void 본문_링크와_첨부파일을_파싱_대상으로_포함한다() {
        FakeDocumentParseClient parseClient = new FakeDocumentParseClient();
        ArticleAiSummaryProperties properties = new ArticleAiSummaryProperties();
        properties.setMaxDocumentsPerArticle(3);
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        when(s3Client.getDomainUrlPrefix()).thenReturn("https://static.koreatech.in/");
        ArticleSummarySourceReader reader = new ArticleSummarySourceReader(parseClient, properties, s3Client);
        ArticleSummarySourceSeed seed = new ArticleSummarySourceSeed(
            1,
            "장학금 안내",
            """
                <p>신청 안내입니다.</p>
                <a href="https://static.koreatech.in/files/scholarship.pdf">장학금 안내문</a>
                """,
            "학생처",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of(new ArticleAttachmentSeed(
                10,
                "신청서.docx",
                "https://static.koreatech.in/files/application.docx",
                "hash",
                LocalDateTime.of(2026, 5, 1, 10, 0)
            ))
        );

        ArticleSummarySource source = reader.read(seed);

        assertThat(parseClient.requests)
            .extracting(DocumentParseRequest::url)
            .containsExactly(
                "https://static.koreatech.in/files/application.docx",
                "https://static.koreatech.in/files/scholarship.pdf"
            );
        assertThat(source.attachmentTexts()).hasSize(2);
        assertThat(source.attachmentTexts().get(0)).contains("파일명: 신청서.docx");
        assertThat(source.attachmentTexts().get(1)).contains("파일명: scholarship.pdf");
        assertThat(source.attachmentTexts().get(1)).contains("제출 서류: 신청서");
    }

    @Test
    void 본문에_텍스트로_노출된_이미지_URL도_파싱_대상으로_포함한다() {
        FakeDocumentParseClient parseClient = new FakeDocumentParseClient();
        ArticleAiSummaryProperties properties = new ArticleAiSummaryProperties();
        properties.setMaxDocumentsPerArticle(3);
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        when(s3Client.getDomainUrlPrefix()).thenReturn("https://static.koreatech.in/");
        ArticleSummarySourceReader reader = new ArticleSummarySourceReader(parseClient, properties, s3Client);
        ArticleSummarySourceSeed seed = new ArticleSummarySourceSeed(
            1,
            "포스터 안내",
            """
                <p>자세한 내용은 포스터를 확인하세요.</p>
                <p>https://static.koreatech.in/images/poster.png.</p>
                """,
            "학생처",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of()
        );

        ArticleSummarySource source = reader.read(seed);

        assertThat(parseClient.requests)
            .extracting(DocumentParseRequest::url)
            .containsExactly("https://static.koreatech.in/images/poster.png");
        assertThat(source.attachmentTexts()).hasSize(1);
        assertThat(source.attachmentTexts().get(0)).contains("파일명: poster.png");
    }

    @Test
    void koreatech_ac_kr_하위_도메인_첨부_URL도_파싱_대상으로_포함한다() {
        FakeDocumentParseClient parseClient = new FakeDocumentParseClient();
        ArticleAiSummaryProperties properties = new ArticleAiSummaryProperties();
        properties.setMaxDocumentsPerArticle(3);
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        when(s3Client.getDomainUrlPrefix()).thenReturn("https://static.koreatech.in/");
        ArticleSummarySourceReader reader = new ArticleSummarySourceReader(parseClient, properties, s3Client);
        ArticleSummarySourceSeed seed = new ArticleSummarySourceSeed(
            1,
            "학사 안내",
            "<p>첨부 문서를 확인하세요.</p>",
            "학사팀",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of(new ArticleAttachmentSeed(
                10,
                "notice.pdf",
                "https://portal.koreatech.ac.kr/files/notice.pdf",
                "hash",
                LocalDateTime.of(2026, 5, 1, 10, 0)
            ))
        );

        ArticleSummarySource source = reader.read(seed);

        assertThat(parseClient.requests)
            .extracting(DocumentParseRequest::url)
            .containsExactly("https://portal.koreatech.ac.kr/files/notice.pdf");
        assertThat(source.attachmentTexts()).hasSize(1);
        assertThat(source.attachmentTexts().get(0)).contains("파일명: notice.pdf");
    }

    @Test
    void 첨부파일명에_용량_표시가_있어도_확장자를_인식한다() {
        FakeDocumentParseClient parseClient = new FakeDocumentParseClient();
        ArticleAiSummaryProperties properties = new ArticleAiSummaryProperties();
        properties.setMaxDocumentsPerArticle(3);
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        when(s3Client.getDomainUrlPrefix()).thenReturn("https://static.koreatech.in/");
        ArticleSummarySourceReader reader = new ArticleSummarySourceReader(parseClient, properties, s3Client);
        ArticleSummarySourceSeed seed = new ArticleSummarySourceSeed(
            1,
            "홍보대사 모집",
            "<p>첨부 문서를 확인하세요.</p>",
            "학생처",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of(new ArticleAttachmentSeed(
                10,
                "2025학년도 온라인 홍보대사 한온 2기 모집 공고.pdf(256 KB)",
                "https://portal.koreatech.ac.kr/ctt/bb/bulletin?b=14&p=33894&a=fd&fs=2",
                "hash",
                LocalDateTime.of(2026, 5, 1, 10, 0)
            ))
        );

        ArticleSummarySource source = reader.read(seed);

        assertThat(parseClient.requests)
            .extracting(DocumentParseRequest::url)
            .containsExactly("https://portal.koreatech.ac.kr/ctt/bb/bulletin?b=14&p=33894&a=fd&fs=2");
        assertThat(source.attachmentTexts()).hasSize(1);
        assertThat(source.attachmentTexts().get(0))
            .contains("파일명: 2025학년도 온라인 홍보대사 한온 2기 모집 공고.pdf(256 KB)");
    }

    @Test
    void 첨부_파싱에_실패해도_본문만으로_요약_입력을_구성한다() {
        ArticleDocumentParseClient parseClient = request -> {
            throw new IllegalStateException("parse failed");
        };
        ArticleAiSummaryProperties properties = new ArticleAiSummaryProperties();
        properties.setMaxDocumentsPerArticle(3);
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        when(s3Client.getDomainUrlPrefix()).thenReturn("https://static.koreatech.in/");
        ArticleSummarySourceReader reader = new ArticleSummarySourceReader(parseClient, properties, s3Client);
        ArticleSummarySourceSeed seed = new ArticleSummarySourceSeed(
            1,
            "장학금 안내",
            "<p>신청 기간은 5월 20일까지입니다.</p>",
            "학생처",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of(new ArticleAttachmentSeed(
                10,
                "신청서.docx",
                "https://static.koreatech.in/files/application.docx",
                "hash",
                LocalDateTime.of(2026, 5, 1, 10, 0)
            ))
        );

        ArticleSummarySource source = reader.read(seed);

        assertThat(source.contentText()).isEqualTo("신청 기간은 5월 20일까지입니다.");
        assertThat(source.attachmentTexts()).isEmpty();
        assertThat(source.hasTemporaryAttachmentFailure()).isFalse();
        assertThat(source.mergedText()).isEqualTo("신청 기간은 5월 20일까지입니다.");
    }

    @Test
    void 첨부_파싱이_일시_실패하면_본문은_유지하고_일시_실패_여부를_표시한다() {
        ArticleDocumentParseClient parseClient = request -> {
            throw new ArticleSummaryExternalApiException("rate limited", true, null);
        };
        ArticleAiSummaryProperties properties = new ArticleAiSummaryProperties();
        properties.setMaxDocumentsPerArticle(3);
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        when(s3Client.getDomainUrlPrefix()).thenReturn("https://static.koreatech.in/");
        ArticleSummarySourceReader reader = new ArticleSummarySourceReader(parseClient, properties, s3Client);
        ArticleSummarySourceSeed seed = new ArticleSummarySourceSeed(
            1,
            "장학금 안내",
            "<p>신청 기간은 5월 20일까지입니다.</p>",
            "학생처",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of(new ArticleAttachmentSeed(
                10,
                "신청서.docx",
                "https://static.koreatech.in/files/application.docx",
                "hash",
                LocalDateTime.of(2026, 5, 1, 10, 0)
            ))
        );

        ArticleSummarySource source = reader.read(seed);

        assertThat(source.contentText()).isEqualTo("신청 기간은 5월 20일까지입니다.");
        assertThat(source.attachmentTexts()).isEmpty();
        assertThat(source.hasTemporaryAttachmentFailure()).isTrue();
        assertThat(source.mergedText()).isEqualTo("신청 기간은 5월 20일까지입니다.");
    }

    @Test
    void 첨부_파싱이_429로_제한되면_본문만으로_요약하지_않고_재시도_예외를_전파한다() {
        ArticleDocumentParseClient parseClient = request -> {
            throw new ArticleSummaryExternalApiException("rate limited", true, Duration.ofMinutes(1));
        };
        ArticleAiSummaryProperties properties = new ArticleAiSummaryProperties();
        properties.setMaxDocumentsPerArticle(3);
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        when(s3Client.getDomainUrlPrefix()).thenReturn("https://static.koreatech.in/");
        ArticleSummarySourceReader reader = new ArticleSummarySourceReader(parseClient, properties, s3Client);
        ArticleSummarySourceSeed seed = new ArticleSummarySourceSeed(
            1,
            "장학금 안내",
            "<p>신청 기간은 5월 20일까지입니다.</p>",
            "학생처",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of(new ArticleAttachmentSeed(
                10,
                "신청서.docx",
                "https://static.koreatech.in/files/application.docx",
                "hash",
                LocalDateTime.of(2026, 5, 1, 10, 0)
            ))
        );

        assertThatThrownBy(() -> reader.read(seed))
            .isInstanceOf(ArticleSummaryExternalApiException.class)
            .satisfies(exception -> assertThat(((ArticleSummaryExternalApiException)exception).getRetryAfter())
                .isEqualTo(Duration.ofMinutes(1)));
    }

    @Test
    void 허용된_koreatech_하위_도메인_본문_URL이면_URL_내용을_조회해_요약_입력으로_사용한다() {
        FakeDocumentParseClient parseClient = new FakeDocumentParseClient();
        ArticleAiSummaryProperties properties = new ArticleAiSummaryProperties();
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        when(s3Client.getDomainUrlPrefix()).thenReturn("https://static.koreatech.in/");
        when(s3Client.getContentFromUrl("https://stage-static.koreatech.in/articles/content/notice.txt"))
            .thenReturn("<p>신청 기간은 5월 20일까지입니다.</p>");
        ArticleSummarySourceReader reader = new ArticleSummarySourceReader(parseClient, properties, s3Client);
        ArticleSummarySourceSeed seed = new ArticleSummarySourceSeed(
            1,
            "장학금 안내",
            "https://stage-static.koreatech.in/articles/content/notice.txt",
            "학생처",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of()
        );

        ArticleSummarySource source = reader.read(seed);

        assertThat(source.contentText()).isEqualTo("신청 기간은 5월 20일까지입니다.");
        assertThat(source.mergedText()).isEqualTo("신청 기간은 5월 20일까지입니다.");

        when(s3Client.getContentFromUrl(seed.content())).thenThrow(new IllegalStateException("temporary timeout"));
        assertThatThrownBy(() -> reader.read(seed))
            .isInstanceOf(ArticleSummaryExternalApiException.class)
            .satisfies(exception -> assertThat(((ArticleSummaryExternalApiException)exception).isRetryable()).isTrue());
    }

    @Test
    void 공개_공지_Worker의_본문을_요약_원문으로_읽는다() {
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        String url = "https://koin-notice-batch.bcsdlab.workers.dev/articles/content/board_7/"
            + "a".repeat(64) + ".txt";
        when(s3Client.getContentFromUrl(url)).thenReturn("<div>학사 일정 변경</div>");
        var reader = new ArticleSummarySourceReader(new FakeDocumentParseClient(), new ArticleAiSummaryProperties(),
            s3Client);
        var seed = new ArticleSummarySourceSeed(1, "학사 공지", url, "학사팀",
            LocalDate.of(2026, 12, 31), LocalDateTime.of(2026, 12, 31, 10, 0), List.of());
        assertThat(reader.read(seed).contentText()).isEqualTo("학사 일정 변경");
    }

    @Test
    void 이미_가져온_HTML은_요약_fingerprint_계산에서_다시_조회하지_않는다() {
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        var reader = new ArticleSummarySourceReader(new FakeDocumentParseClient(), new ArticleAiSummaryProperties(), s3Client);
        var seed = new ArticleSummarySourceSeed(1, "공지", "<p>신청 기간은 5월 20일까지입니다.</p>",
            "학생처", LocalDate.of(2026, 5, 1), LocalDateTime.of(2026, 5, 1, 10, 0), List.of());

        assertThat(reader.createFingerprint(seed)).isEqualTo(reader.read(seed).fingerprint());
        verifyNoInteractions(s3Client);
    }

    @Test
    void 본문_URL과_조회된_본문은_같은_fingerprint를_사용한다() {
        FakeDocumentParseClient parseClient = new FakeDocumentParseClient();
        ArticleAiSummaryProperties properties = new ArticleAiSummaryProperties();
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        when(s3Client.getDomainUrlPrefix()).thenReturn("https://static.koreatech.in/");
        when(s3Client.getContentFromUrl("https://stage-static.koreatech.in/articles/content/notice.txt"))
            .thenReturn("<p>신청 기간은 5월 20일까지입니다.</p>");
        ArticleSummarySourceReader reader = new ArticleSummarySourceReader(parseClient, properties, s3Client);
        ArticleSummarySourceSeed urlSeed = new ArticleSummarySourceSeed(
            1,
            "장학금 안내",
            "https://stage-static.koreatech.in/articles/content/notice.txt",
            "학생처",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of()
        );
        ArticleSummarySourceSeed resolvedSeed = new ArticleSummarySourceSeed(
            1,
            "장학금 안내",
            "<p>신청 기간은 5월 20일까지입니다.</p>",
            "학생처",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of()
        );

        String urlFingerprint = reader.createFingerprint(urlSeed);
        String resolvedFingerprint = reader.createFingerprint(resolvedSeed);

        assertThat(urlFingerprint).isEqualTo(resolvedFingerprint);

        when(s3Client.getContentFromUrl(urlSeed.content())).thenThrow(new IllegalStateException("temporary timeout"));
        String unavailableFingerprint = reader.createFingerprint(urlSeed);
        assertThat(unavailableFingerprint).hasSize(64).isNotEqualTo(resolvedFingerprint);
        assertThat(reader.createFingerprint(urlSeed)).isEqualTo(unavailableFingerprint);

        doReturn(resolvedSeed.content()).when(s3Client).getContentFromUrl(urlSeed.content());
        assertThat(reader.createFingerprint(urlSeed)).isEqualTo(resolvedFingerprint);
    }

    @Test
    void 본문이_URL로_시작하는_일반_텍스트이면_URL_본문으로_간주하지_않는다() {
        FakeDocumentParseClient parseClient = new FakeDocumentParseClient();
        ArticleAiSummaryProperties properties = new ArticleAiSummaryProperties();
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        when(s3Client.getDomainUrlPrefix()).thenReturn("https://static.koreatech.in/");
        ArticleSummarySourceReader reader = new ArticleSummarySourceReader(parseClient, properties, s3Client);
        ArticleSummarySourceSeed seed = new ArticleSummarySourceSeed(
            1,
            "장학금 안내",
            "https://portal.koreatech.ac.kr 공지에서 신청 기간은 5월 20일까지입니다.",
            "학생처",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of()
        );

        ArticleSummarySource source = reader.read(seed);

        assertThat(source.contentText()).isEqualTo("https://portal.koreatech.ac.kr 공지에서 신청 기간은 5월 20일까지입니다.");
        assertThat(source.mergedText()).isEqualTo("https://portal.koreatech.ac.kr 공지에서 신청 기간은 5월 20일까지입니다.");
        verify(s3Client, never()).getContentFromUrl("https://portal.koreatech.ac.kr 공지에서 신청 기간은 5월 20일까지입니다.");
    }

    @Test
    void 허용되지_않은_본문_URL은_요약_입력에서_제외한다() {
        FakeDocumentParseClient parseClient = new FakeDocumentParseClient();
        ArticleAiSummaryProperties properties = new ArticleAiSummaryProperties();
        S3ClientWrapper s3Client = mock(S3ClientWrapper.class);
        when(s3Client.getDomainUrlPrefix()).thenReturn("https://static.koreatech.in/");
        ArticleSummarySourceReader reader = new ArticleSummarySourceReader(parseClient, properties, s3Client);
        ArticleSummarySourceSeed seed = new ArticleSummarySourceSeed(
            1,
            "장학금 안내",
            "https://stage-static.koreatech.in.evil.com/articles/content/notice.txt",
            "학생처",
            LocalDate.of(2026, 5, 1),
            LocalDateTime.of(2026, 5, 1, 10, 0),
            List.of()
        );

        ArticleSummarySource source = reader.read(seed);

        assertThat(source.contentText()).isEmpty();
        assertThat(source.mergedText()).isEmpty();
        verify(s3Client, never()).getContentFromUrl("https://stage-static.koreatech.in.evil.com/articles/content/notice.txt");
    }

    private static class FakeDocumentParseClient implements ArticleDocumentParseClient {

        private final List<DocumentParseRequest> requests = new ArrayList<>();

        @Override
        public String parse(DocumentParseRequest request) {
            requests.add(request);
            return "대상: 재학생\n제출 서류: 신청서";
        }
    }
}
