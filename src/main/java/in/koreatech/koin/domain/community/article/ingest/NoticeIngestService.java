package in.koreatech.koin.domain.community.article.ingest;

import static in.koreatech.koin.global.code.ApiResponseCode.INVALID_REQUEST_BODY;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;

import in.koreatech.koin.domain.community.article.model.SchoolNotice;
import in.koreatech.koin.domain.community.keyword.dto.KeywordNotificationRequest;
import in.koreatech.koin.domain.community.keyword.service.KeywordService;
import in.koreatech.koin.global.exception.CustomException;

@Service
public class NoticeIngestService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final String PORTAL = "https://portal.koreatech.ac.kr/ctt/bb/bulletin";
    private static final String JOB = "https://job.koreatech.ac.kr/Community/Notice/NoticeView.aspx?nnum=";
    private static final String JOB_ATTACHMENT =
        "https://job.koreatech.ac.kr/App/System/Common/DownLoadAction.aspx?fN=";
    private static final Timestamp JOB_NOTICE_START_DATE = Timestamp.valueOf("2026-09-28 00:00:00");
    private static final Map<Integer, Integer> PORTAL_BOARDS =
        Map.of(5, 14, 6, 15, 7, 16, 12, 151, 13, 21);
    private static final String SHA256 = "[0-9a-f]{64}";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final KeywordService keywordService;
    private final Clock clock;
    private final String origin;
    private final boolean notificationsEnabled;

    public NoticeIngestService(JdbcTemplate jdbc, NamedParameterJdbcTemplate namedJdbc,
        KeywordService keywordService, Clock clock,
        @Value("${notice.ingest.origin:https://koin-notice-batch.bcsdlab.workers.dev}") String origin,
        @Value("${notice.ingest.notifications:false}") boolean notificationsEnabled
    ) {
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
        this.keywordService = keywordService;
        this.clock = clock;
        this.origin = origin;
        this.notificationsEnabled = notificationsEnabled;
    }

    @Transactional(readOnly = true)
    public CandidatesResponse candidates(JsonNode body) {
        requireFields(body, Set.of("boardId", "posts"));
        int boardId = boardId(body);
        List<Integer> current = posts(body.get("posts"), 100);
        if (current.isEmpty() && !isJobBoard(boardId)) {
            throw invalid();
        }
        Set<Integer> present = new HashSet<>(current);
        LinkedHashSet<Integer> result = new LinkedHashSet<>();
        List<Integer> recent = candidateWindow(boardId, 120, 0);
        collectCandidates(recent, present, result, 40);
        int day = (int) Math.floorMod(clock.instant().atZone(KST).toLocalDate().toEpochDay(), 30);
        List<Integer> older = candidateWindow(boardId, 60, 120 + day * 60);
        collectCandidates(older, present, result, 60);
        collectCandidates(recent, present, result, 60);
        return new CandidatesResponse(new ArrayList<>(result));
    }

    private List<Integer> candidateWindow(int boardId, int limit, int offset) {
        if (isJobBoard(boardId)) {
            return jdbc.queryForList("""
                SELECT ka.portal_num FROM new_koreatech_articles ka
                JOIN new_articles a ON a.id = ka.article_id
                WHERE a.board_id = ? AND a.is_deleted = 0 AND ka.is_deleted = 0
                AND ka.registered_at >= ?
                ORDER BY ka.portal_num DESC LIMIT ? OFFSET ?
                """, Integer.class, boardId, JOB_NOTICE_START_DATE, limit, offset);
        }
        return jdbc.queryForList("""
            SELECT ka.portal_num FROM new_koreatech_articles ka
            JOIN new_articles a ON a.id = ka.article_id
            WHERE a.board_id = ? AND a.is_deleted = 0 AND ka.is_deleted = 0
            ORDER BY ka.portal_num DESC LIMIT ? OFFSET ?
            """, Integer.class, boardId, limit, offset);
    }

    private static void collectCandidates(List<Integer> source, Set<Integer> present,
        Set<Integer> result, int target
    ) {
        for (Integer post : source) {
            if (result.size() >= target) {
                break;
            }
            if (!present.contains(post)) {
                result.add(post);
            }
        }
    }

    @Transactional
    public SnapshotResponse snapshot(JsonNode body) {
        requireFields(body, Set.of("boardId", "observedAt", "articles", "withdrawn"));
        int boardId = boardId(body);
        long observedAt = longValue(body.get("observedAt"));
        long now = clock.millis();
        if (observedAt < now - 3_600_000L || observedAt > now + 60_000L) {
            throw invalid();
        }
        List<IncomingArticle> articles = articles(body.get("articles"), boardId);
        List<Integer> withdrawn = posts(body.get("withdrawn"), 100);
        Set<Integer> incoming = new HashSet<>();
        for (IncomingArticle article : articles) {
            incoming.add(article.post());
        }
        if (withdrawn.stream().anyMatch(incoming::contains)) {
            throw invalid();
        }

        // This existing board row is the serialization point for competing snapshots; never lock the whole table.
        List<Boolean> boards = jdbc.queryForList(
            "SELECT is_notice FROM boards WHERE id = ? AND is_deleted = 0 FOR UPDATE", Boolean.class, boardId);
        if (boards.size() != 1) {
            throw invalid();
        }
        boolean notice = boards.get(0);
        Set<Integer> allPosts = new HashSet<>(incoming);
        allPosts.addAll(withdrawn);
        Map<Integer, ExistingArticle> existing = findExisting(boardId, allPosts);
        if (!existing.keySet().containsAll(withdrawn)) {
            throw invalid();
        }
        List<CreatedArticle> created = new ArrayList<>();
        for (IncomingArticle article : articles) {
            ExistingArticle old = existing.get(article.post());
            if (old == null) {
                int id = insert(boardId, notice, article);
                syncAttachments(id, article.attachments());
                long registeredAt = article.registeredAt().atZone(KST).toInstant().toEpochMilli();
                if (registeredAt >= observedAt - 86_400_000L && registeredAt <= observedAt + 60_000L) {
                    created.add(new CreatedArticle(article.post(), id));
                }
            } else if (!old.articleDeleted() && !old.portalDeleted()) {
                update(old, boardId, notice, article);
                syncAttachments(old.id(), article.attachments());
            }
            // Moderated/deleted records are not restored by a source snapshot.
        }
        int removed = 0;
        for (int post : withdrawn) {
            ExistingArticle old = existing.get(post);
            if (!old.articleDeleted() || !old.portalDeleted()) {
                jdbc.update("UPDATE new_articles SET is_deleted = 1 WHERE id = ? AND board_id = ? AND is_deleted = 0",
                    old.id(), boardId);
                jdbc.update("UPDATE new_koreatech_articles SET is_deleted = 1 WHERE article_id = ? AND is_deleted = 0",
                    old.id());
                if (!old.articleDeleted() && !old.portalDeleted()) {
                    removed++;
                }
            }
        }
        if (notificationsEnabled && !created.isEmpty()) {
            Set<Integer> ids = new HashSet<>();
            for (CreatedArticle article : created) {
                ids.add(article.id());
            }
            // KeywordService publishes events inside this transaction; listener delivers AFTER_COMMIT only.
            keywordService.sendKeywordNotification(new KeywordNotificationRequest(ids));
        }
        return new SnapshotResponse(boardId, articles.size(), removed, created);
    }

    private Map<Integer, ExistingArticle> findExisting(int boardId, Set<Integer> posts) {
        if (posts.isEmpty()) {
            return Map.of();
        }
        Map<Integer, ExistingArticle> result = new HashMap<>();
        namedJdbc.query("""
            SELECT a.id, a.title, a.content, a.hit, a.is_notice, a.is_deleted AS article_deleted,
                ka.portal_num, ka.portal_hit, ka.author, ka.url, ka.registered_at,
                ka.is_deleted AS portal_deleted
            FROM new_articles a JOIN new_koreatech_articles ka ON ka.article_id = a.id
            WHERE a.board_id = :boardId AND ka.portal_num IN (:posts)
            """, new MapSqlParameterSource("boardId", boardId).addValue("posts", posts), rs -> {
                ExistingArticle row = new ExistingArticle(rs.getInt("id"), rs.getString("title"),
                    rs.getString("content"), rs.getInt("hit"), rs.getBoolean("is_notice"),
                    rs.getBoolean("article_deleted"), rs.getInt("portal_num"), rs.getInt("portal_hit"),
                    rs.getString("author"), rs.getString("url"), rs.getTimestamp("registered_at"),
                    rs.getBoolean("portal_deleted"));
                if (result.putIfAbsent(row.post(), row) != null) {
                    throw invalid();
                }
            });
        return result;
    }

    private int insert(int boardId, boolean notice, IncomingArticle article) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO new_articles(board_id, title, content, hit, is_notice)
                VALUES (?, ?, ?, 0, ?)
                """, Statement.RETURN_GENERATED_KEYS);
            statement.setInt(1, boardId);
            statement.setString(2, article.title());
            statement.setString(3, contentUrl(boardId, article.contentSha256()));
            statement.setBoolean(4, notice);
            return statement;
        }, keys);
        int id = Objects.requireNonNull(keys.getKey()).intValue();
        jdbc.update("""
            INSERT INTO new_koreatech_articles(article_id, author, portal_num, portal_hit, url, registered_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """, id, article.author(), article.post(), article.hit(), originalUrl(boardId, article.post()),
            Timestamp.valueOf(article.registeredAt()));
        return id;
    }

    private void update(ExistingArticle old, int boardId, boolean notice, IncomingArticle article) {
        String contentUrl = contentUrl(boardId, article.contentSha256());
        // Legacy crawler kept the portal count in a.hit. Once a Worker URL replaces legacy HTML,
        // hit is strictly KOIN-local; relative subtraction avoids overwriting concurrent KOIN visits.
        boolean legacyHit = old.portalHit() == 0 && old.hit() > 0
            && (old.content() == null || !old.content().startsWith(origin + "/articles/content/board_"));
        if (!old.title().equals(article.title()) || !Objects.equals(old.content(), contentUrl)
            || old.isNotice() != notice || legacyHit) {
            jdbc.update("""
                UPDATE new_articles SET title = ?, content = ?, is_notice = ?,
                    hit = CASE WHEN ? THEN GREATEST(0, CAST(hit AS SIGNED) - ?) ELSE hit END
                WHERE id = ? AND board_id = ? AND is_deleted = 0
                """, article.title(), contentUrl, notice, legacyHit, article.hit(), old.id(), boardId);
        }
        String url = originalUrl(boardId, article.post());
        Timestamp registeredAt = Timestamp.valueOf(article.registeredAt());
        if (old.portalHit() != article.hit() || !old.author().equals(article.author())
            || !old.url().equals(url) || !Objects.equals(old.registeredAt(), registeredAt)) {
            jdbc.update("""
                UPDATE new_koreatech_articles SET portal_hit = ?, author = ?, url = ?, registered_at = ?
                WHERE article_id = ? AND is_deleted = 0
                """, article.hit(), article.author(), url, registeredAt, old.id());
        }
    }

    private void syncAttachments(int articleId, List<IncomingAttachment> incoming) {
        Map<String, StoredAttachment> stored = new HashMap<>();
        jdbc.query("""
            SELECT id, hash, name, url, is_deleted FROM article_attachments
            WHERE article_id = ? LIMIT 10001
            """, rs -> {
                if (stored.size() >= 10_000) {
                    throw invalid();
                }
                String hash = HexFormat.of().formatHex(rs.getBytes("hash"));
                stored.put(hash, new StoredAttachment(rs.getInt("id"), rs.getString("name"),
                    rs.getString("url"), rs.getBoolean("is_deleted")));
            }, articleId);
        for (IncomingAttachment attachment : incoming) {
            StoredAttachment old = stored.remove(attachment.sha256());
            if (old == null) {
                jdbc.update("""
                    INSERT INTO article_attachments(article_id, hash, name, url)
                    VALUES (?, ?, ?, ?)
                    """, articleId, HexFormat.of().parseHex(attachment.sha256()), attachment.name(), attachment.url());
            } else if (old.deleted() || !old.name().equals(attachment.name()) || !old.url().equals(attachment.url())) {
                jdbc.update("""
                    UPDATE article_attachments SET is_deleted = 0, name = ?, url = ? WHERE id = ? AND article_id = ?
                    """, attachment.name(), attachment.url(), old.id(), articleId);
            }
        }
        for (StoredAttachment old : stored.values()) {
            if (!old.deleted()) {
                jdbc.update("UPDATE article_attachments SET is_deleted = 1 WHERE id = ? AND article_id = ?",
                    old.id(), articleId);
            }
        }
    }

    private String contentUrl(int boardId, String hash) {
        return origin + "/articles/content/board_" + boardId + "/" + hash + ".txt";
    }

    private static String originalUrl(int boardId, int post) {
        if (isJobBoard(boardId)) {
            return JOB + post;
        }
        return PORTAL + "?b=" + portalBoard(boardId) + "&ls=60&ln=1&dm=r&p=" + post;
    }

    private static int portalBoard(int boardId) {
        Integer board = PORTAL_BOARDS.get(boardId);
        if (board == null) {
            throw invalid();
        }
        return board;
    }

    private static boolean isJobBoard(int boardId) {
        return boardId == 8;
    }

    private static boolean validAttachmentUrl(int boardId, int post, String url) {
        if (isJobBoard(boardId)) {
            if (!url.startsWith(JOB_ATTACHMENT) || url.indexOf('&') >= 0 || url.indexOf('#') >= 0) {
                return false;
            }
            try {
                String query = URI.create(url).getRawQuery();
                return !URLDecoder.decode(query.substring("fN=".length()), StandardCharsets.UTF_8).isBlank();
            } catch (IllegalArgumentException e) {
                return false;
            }
        }
        return url.matches("https://portal\\.koreatech\\.ac\\.kr/ctt/bb/bulletin\\?b="
            + portalBoard(boardId) + "&p=" + post + "&a=fd&fs=[1-9][0-9]*");
    }

    private static List<IncomingArticle> articles(JsonNode values, int boardId) {
        if (values == null || !values.isArray() || values.size() > 100
            || (values.isEmpty() && !isJobBoard(boardId))) {
            throw invalid();
        }
        List<IncomingArticle> result = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (JsonNode value : values) {
            requireFields(value, Set.of("post", "title", "author", "registeredAt", "hit", "contentSha256", "attachments"));
            int post = positiveInt(value.get("post"));
            if (!seen.add(post)) {
                throw invalid();
            }
            String title = text(value.get("title"), 255);
            String author = text(value.get("author"), 50);
            String date = text(value.get("registeredAt"), 19);
            if (!date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}")) {
                throw invalid();
            }
            LocalDateTime registeredAt;
            try {
                registeredAt = LocalDateTime.parse(date);
            } catch (RuntimeException e) {
                throw invalid();
            }
            int hit = nonnegativeInt(value.get("hit"));
            String contentHash = hash(value.get("contentSha256"));
            JsonNode attachments = value.get("attachments");
            if (attachments == null || !attachments.isArray() || attachments.size() > 50) {
                throw invalid();
            }
            List<IncomingAttachment> files = new ArrayList<>();
            Set<String> hashes = new HashSet<>();
            for (JsonNode file : attachments) {
                requireFields(file, Set.of("name", "url", "sha256"));
                String name = text(file.get("name"), 1024);
                String url = text(file.get("url"), 2048);
                if (!validAttachmentUrl(boardId, post, url)) {
                    throw invalid();
                }
                String fileHash = hash(file.get("sha256"));
                if (!hashes.add(fileHash)) {
                    throw invalid();
                }
                files.add(new IncomingAttachment(name, url, fileHash));
            }
            result.add(new IncomingArticle(post, title, author, registeredAt, hit, contentHash, files));
        }
        return result;
    }

    private static List<Integer> posts(JsonNode values, int limit) {
        if (values == null || !values.isArray() || values.size() > limit) {
            throw invalid();
        }
        List<Integer> posts = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (JsonNode value : values) {
            int post = positiveInt(value);
            if (!seen.add(post)) {
                throw invalid();
            }
            posts.add(post);
        }
        return posts;
    }

    private static int boardId(JsonNode body) {
        int boardId = positiveInt(body.get("boardId"));
        if (!SchoolNotice.BOARD_IDS.contains(boardId)) {
            throw invalid();
        }
        return boardId;
    }

    private static String hash(JsonNode value) {
        String hash = text(value, 64);
        if (!hash.matches(SHA256)) {
            throw invalid();
        }
        return hash;
    }

    private static String text(JsonNode value, int maxLength) {
        if (value == null || !value.isTextual() || value.textValue().isBlank()
            || value.textValue().length() > maxLength) {
            throw invalid();
        }
        return value.textValue();
    }

    private static int positiveInt(JsonNode value) {
        int number = nonnegativeInt(value);
        if (number == 0) {
            throw invalid();
        }
        return number;
    }

    private static int nonnegativeInt(JsonNode value) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0) {
            throw invalid();
        }
        return value.intValue();
    }

    private static long longValue(JsonNode value) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw invalid();
        }
        return value.longValue();
    }

    private static void requireFields(JsonNode value, Set<String> fields) {
        if (value == null || !value.isObject() || value.size() != fields.size()) {
            throw invalid();
        }
        value.fieldNames().forEachRemaining(name -> {
            if (!fields.contains(name)) {
                throw invalid();
            }
        });
    }

    private static CustomException invalid() {
        return CustomException.of(INVALID_REQUEST_BODY);
    }

    public record CandidatesResponse(List<Integer> posts) {
    }

    public record SnapshotResponse(int boardId, int accepted, int withdrawn, List<CreatedArticle> created) {
    }

    public record CreatedArticle(int post, int id) {
    }

    private record IncomingArticle(int post, String title, String author, LocalDateTime registeredAt,
        int hit, String contentSha256, List<IncomingAttachment> attachments) {
    }

    private record IncomingAttachment(String name, String url, String sha256) {
    }

    private record ExistingArticle(int id, String title, String content, int hit, boolean isNotice,
        boolean articleDeleted, int post, int portalHit, String author, String url,
        Timestamp registeredAt, boolean portalDeleted) {
    }

    private record StoredAttachment(int id, String name, String url, boolean deleted) {
    }
}
