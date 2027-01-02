package in.koreatech.koin.acceptance.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import in.koreatech.koin.domain.community.article.ingest.NoticeIngestService;
import in.koreatech.koin.domain.community.article.ingest.NoticeIngestService.SnapshotResponse;
import in.koreatech.koin.domain.community.keyword.dto.KeywordNotificationRequest;
import in.koreatech.koin.domain.community.keyword.service.KeywordService;
import in.koreatech.koin.global.exception.CustomException;

@Testcontainers
class NoticeIngestMySqlTest {

    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.29")
        .withDatabaseName("notice_ingest").withUsername("test").withPassword("test");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ORIGIN = "https://koin-notice-batch.bcsdlab.workers.dev";
    private static JdbcTemplate db;
    private static TransactionTemplate transaction;
    private final KeywordService keywords = mock(KeywordService.class);
    private NoticeIngestService service;

    @BeforeAll
    static void schema() {
        var dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        db = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(new JdbcTransactionManager(dataSource));
        db.update("INSERT INTO boards(id,name,is_notice) VALUES (5,'일반공지',1),(6,'장학공지',1),(7,'학사공지',1),"
            + "(8,'취업공지',1),(12,'현장실습공지',1),(13,'학생생활',0)");
    }

    @BeforeEach
    void reset() {
        db.update("DELETE FROM article_attachments");
        db.update("DELETE FROM new_koreatech_articles");
        db.update("DELETE FROM new_articles");
        service = new NoticeIngestService(db, new NamedParameterJdbcTemplate(db), keywords, CLOCK, ORIGIN, true);
    }

    @Test
    void 동시_재시도에도_글과_신규_알림은_한_번만_생긴다() throws Exception {
        ObjectNode body = snapshot(5, 42);
        var barrier = new CountDownLatch(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var jobs = List.of(1, 2).stream().map(n -> pool.submit(() -> {
                barrier.countDown();
                if (!barrier.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("동시 실행 준비 실패");
                return apply(body).created();
            })).toList();
            var created = jobs.get(0).get(10, TimeUnit.SECONDS);
            var replay = jobs.get(1).get(10, TimeUnit.SECONDS);
            assertThat(created.size() + replay.size()).isEqualTo(1);
            int id = db.queryForObject("SELECT id FROM new_articles WHERE board_id=5 AND is_notice=1", Integer.class);
            verify(keywords).sendKeywordNotification(new KeywordNotificationRequest(Set.of(id)));
            assertThat(db.queryForObject("SELECT content FROM new_articles", String.class))
                .isEqualTo(ORIGIN + "/articles/content/board_5/" + "a".repeat(64) + ".txt");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void 같은_글번호도_게시판별로_분리하고_철회된_글은_재수집해도_복원하지_않는다() {
        apply(snapshot(5, 1));
        apply(snapshot(6, 1));
        apply(snapshot(6, 2));
        ObjectNode candidates = JSON.createObjectNode().put("boardId", 5);
        candidates.putArray("posts").add(3);
        assertThat(service.candidates(candidates).posts()).containsExactly(1);
        ObjectNode current = snapshot(5, 3);
        current.withArray("withdrawn").add(1);
        assertThat(apply(current).withdrawn()).isEqualTo(1);
        assertThat(apply(current).withdrawn()).isZero();
        assertThat(apply(snapshot(5, 1)).created()).isEmpty();
        assertThat(db.queryForList("""
            SELECT a.board_id FROM new_articles a JOIN new_koreatech_articles k ON k.article_id=a.id
            WHERE k.portal_num=1 AND a.is_deleted=0 AND k.is_deleted=0
            """, Integer.class)).containsExactly(6);
    }

    @Test
    void 첫_전환과_재수집은_코인_조회수와_첨부파일을_중복시키지_않는다() {
        db.update("INSERT INTO new_articles(board_id,title,content,hit,is_notice) VALUES (5,'기존','본문',4,1)");
        db.update("""
            INSERT INTO new_koreatech_articles(article_id,author,url,portal_num)
                SELECT id,'기존','old',42 FROM new_articles
            """);
        ObjectNode body = snapshot(5, 42);
        var files = ((ObjectNode)body.get("articles").get(0)).withArray("attachments");
        files.addObject().put("name", "학사 O'Neil 𠮷.hwp").put("sha256", "b".repeat(64))
            .put("url", "https://portal.koreatech.ac.kr/ctt/bb/bulletin?b=14&p=42&a=fd&fs=1");
        assertThat(apply(body).created()).isEmpty();
        db.update("UPDATE new_articles SET hit=hit+7");
        apply(snapshot(5, 42));
        assertThat(db.queryForObject("SELECT is_deleted FROM article_attachments", Boolean.class)).isTrue();
        ((ObjectNode)body.get("articles").get(0)).put("hit", 25);
        apply(body);
        assertThat(db.queryForObject("SELECT name FROM article_attachments WHERE is_deleted=0", String.class))
            .isEqualTo("학사 O'Neil 𠮷.hwp");
        assertThat(db.queryForObject("SELECT hit FROM new_articles", Integer.class)).isEqualTo(7);
        assertThat(db.queryForObject("SELECT portal_hit FROM new_koreatech_articles", Integer.class)).isEqualTo(25);
        verifyNoInteractions(keywords);
    }

    @Test
    void 저장_후_키워드_처리가_실패하면_전체_게시판이_롤백된다() {
        doThrow(new IllegalStateException("키워드 조회 실패")).when(keywords).sendKeywordNotification(any());
        assertThatThrownBy(() -> apply(snapshot(5, 1))).isInstanceOf(IllegalStateException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM new_articles", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM new_koreatech_articles", Integer.class)).isZero();
    }

    @Test
    void 지난_수집_이후의_글만_알리고_오래된_글과_스테이지_글은_알리지_않는다() {
        var old = snapshot(5, 1);
        ((ObjectNode)old.get("articles").get(0)).put("registeredAt", "2026-12-31T08:59:00");
        assertThat(apply(old).created()).isEmpty();
        service = new NoticeIngestService(db, new NamedParameterJdbcTemplate(db), keywords, CLOCK, ORIGIN, false);
        var stage = snapshot(6, 2);
        ((ObjectNode)stage.get("articles").get(0)).put("registeredAt", "2027-01-01T07:00:00");
        assertThat(apply(stage).created()).hasSize(1);
        verifyNoInteractions(keywords);
    }

    @Test
    void 비공개_게시판의_원본_URL과_본문주소와_알림여부를_저장한다() {
        apply(snapshot(8, 245));
        apply(snapshot(12, 364));
        apply(snapshot(13, 54914));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM new_articles", Integer.class)).isEqualTo(3);
        assertThat(db.queryForObject("SELECT content FROM new_articles WHERE board_id=8", String.class))
            .isEqualTo(ORIGIN + "/articles/content/board_8/" + "a".repeat(64) + ".txt");
        assertThat(db.queryForObject("SELECT url FROM new_koreatech_articles WHERE portal_num=245", String.class))
            .isEqualTo("https://job.koreatech.ac.kr/Community/Notice/NoticeView.aspx?nnum=245");
        assertThat(db.queryForObject("SELECT url FROM new_koreatech_articles WHERE portal_num=364", String.class))
            .isEqualTo("https://portal.koreatech.ac.kr/ctt/bb/bulletin?b=151&ls=60&ln=1&dm=r&p=364");
        assertThat(db.queryForObject("SELECT url FROM new_koreatech_articles WHERE portal_num=54914", String.class))
            .isEqualTo("https://portal.koreatech.ac.kr/ctt/bb/bulletin?b=21&ls=60&ln=1&dm=r&p=54914");
        assertThat(db.queryForList("SELECT is_notice FROM new_articles ORDER BY board_id", Boolean.class))
            .containsExactly(true, true, false);
    }

    @Test
    void 게시판_공지_설정을_등록과_재수집에_반영한다() {
        try {
            db.update("UPDATE boards SET is_notice=1 WHERE id=13");
            apply(snapshot(13, 42));
            assertThat(db.queryForObject("SELECT is_notice FROM new_articles", Boolean.class)).isTrue();
            db.update("UPDATE boards SET is_notice=0 WHERE id=13");
            assertThat(apply(snapshot(13, 42)).created()).isEmpty();
            assertThat(db.queryForObject("SELECT is_notice FROM new_articles", Boolean.class)).isFalse();
        } finally {
            db.update("UPDATE boards SET is_notice=0 WHERE id=13");
        }
    }

    @Test
    void 취업공지_파일명의_특수문자를_보존하되_단일_fN만_허용한다() {
        String prefix = "https://job.koreatech.ac.kr/App/System/Common/DownLoadAction.aspx?fN=";
        ObjectNode job = snapshot(8, 246);
        ObjectNode file = ((ObjectNode)job.get("articles").get(0)).withArray("attachments").addObject()
            .put("name", "공고.pdf").put("sha256", "c".repeat(64));
        for (String invalid : List.of("", "%20+", "a&fN=b", "a&other=b", "a#fragment", "%xx", "a\nb")) {
            file.put("url", prefix + invalid);
            assertThatThrownBy(() -> apply(job)).isInstanceOf(CustomException.class);
        }
        String url = prefix + "folder/(2027)/A%2BB%26C==";
        file.put("url", url);
        assertThat(apply(job).created()).hasSize(1);
        assertThat(db.queryForObject("SELECT url FROM article_attachments", String.class)).isEqualTo(url);
    }

    @Test
    void 취업공지_첨부와_빈_목록과_소급_철회_경계를_검증한다() {
        ObjectNode job = snapshot(8, 245);
        ((ObjectNode)job.get("articles").get(0)).withArray("attachments").addObject()
            .put("name", "공고.pdf").put("sha256", "b".repeat(64))
            .put("url", "https://job.koreatech.ac.kr/App/System/Common/DownLoadAction.aspx?fN=OCe%2bX%2fY%3d");
        assertThat(apply(job).created()).hasSize(1);
        assertThat(db.queryForObject("SELECT url FROM article_attachments", String.class))
            .isEqualTo("https://job.koreatech.ac.kr/App/System/Common/DownLoadAction.aspx?fN=OCe%2bX%2fY%3d");

        var empty = JSON.createObjectNode().put("boardId", 8).put("observedAt", CLOCK.millis());
        empty.putArray("withdrawn");
        empty.putArray("articles");
        assertThat(apply(empty).accepted()).isZero();

        db.update("INSERT INTO new_articles(id,board_id,title,content,hit,is_notice) VALUES (900,8,'옛 글','본문',0,1)");
        db.update("""
            INSERT INTO new_koreatech_articles(article_id,author,url,portal_num,registered_at)
            VALUES (900,'취업팀','old',1,'2026-09-27 23:59:59')
            """);
        db.update("INSERT INTO new_articles(id,board_id,title,content,hit,is_notice) VALUES (901,8,'새 글','본문',0,1)");
        db.update("""
            INSERT INTO new_koreatech_articles(article_id,author,url,portal_num,registered_at)
            VALUES (901,'취업팀','new',2,'2026-09-28 00:00:00')
            """);
        ObjectNode candidates = JSON.createObjectNode().put("boardId", 8);
        candidates.putArray("posts").add(245);
        assertThat(service.candidates(candidates).posts()).containsExactly(2);
        ObjectNode noPosts = JSON.createObjectNode().put("boardId", 8);
        noPosts.putArray("posts");
        assertThat(service.candidates(noPosts).posts()).containsExactly(245, 2);

        ObjectNode wrong = snapshot(8, 246);
        ((ObjectNode)wrong.get("articles").get(0)).withArray("attachments").addObject()
            .put("name", "공고.pdf").put("sha256", "c".repeat(64))
            .put("url", "https://portal.koreatech.ac.kr/ctt/bb/bulletin?b=14&p=246&a=fd&fs=1");
        assertThatThrownBy(() -> apply(wrong)).isInstanceOf(CustomException.class);
    }

    @Test
    void 유효하지_않은_요청은_어떤_게시판도_변경하지_않는다() {
        ObjectNode duplicate = snapshot(5, 1);
        duplicate.withArray("articles").add(duplicate.get("articles").get(0));
        ObjectNode overlap = snapshot(5, 1);
        overlap.withArray("withdrawn").add(1);
        ObjectNode foreign = snapshot(6, 1);
        ((ObjectNode)foreign.get("articles").get(0)).withArray("attachments").addObject().put("name", "신청서")
            .put("sha256", "b".repeat(64)).put("url", "https://portal.koreatech.ac.kr/ctt/bb/bulletin?b=14&p=1&a=fd&fs=1");
        for (var bad : List.of(snapshot(9, 1), snapshot(5, 1).put("observedAt", 0), duplicate, overlap, foreign)) {
            assertThatThrownBy(() -> apply(bad)).isInstanceOf(CustomException.class);
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM new_articles", Integer.class)).isZero();
        verifyNoInteractions(keywords);
    }

    private SnapshotResponse apply(ObjectNode body) {
        return transaction.execute(status -> service.snapshot(body));
    }

    private ObjectNode snapshot(int boardId, int post) {
        var body = JSON.createObjectNode().put("boardId", boardId).put("observedAt", CLOCK.millis());
        body.putArray("withdrawn");
        body.putArray("articles").addObject().put("post", post).put("title", "학사 공지 𠮷").put("author", "학사팀")
            .put("registeredAt", "2026-12-31T21:30:00").put("hit", 10).put("contentSha256", "a".repeat(64))
            .putArray("attachments");
        return body;
    }
}
