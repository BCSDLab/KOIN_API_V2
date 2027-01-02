package in.koreatech.koin.domain.community.article.ingest;

import static in.koreatech.koin.global.code.ApiResponseCode.INVALID_REQUEST_BODY;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.fasterxml.jackson.databind.JsonNode;

import in.koreatech.koin.domain.community.article.model.SchoolNotice;
import in.koreatech.koin.domain.community.keyword.service.KeywordService;
import in.koreatech.koin.global.exception.CustomException;

@Service
public class NoticeKeywordBatchService {
    private static final Duration PENDING_TTL = Duration.ofMinutes(10);
    private static final Duration DEDUP_TTL = Duration.ofDays(14);
    private static final String PREFIX = "notice:keyword:d1:";
    private static final String DELIVERED = "delivered";
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>(
        "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
        Long.class
    );
    private static final DefaultRedisScript<Long> COMMIT = new DefaultRedisScript<>(
        "if redis.call('get', KEYS[1]) == ARGV[1] then "
            + "return redis.call('set', KEYS[1], ARGV[2], 'EX', ARGV[3]) and 1 else return 0 end",
        Long.class
    );

    private final KeywordService keywordService;
    private final StringRedisTemplate redis;
    private final boolean notificationsEnabled;

    public NoticeKeywordBatchService(KeywordService keywordService, StringRedisTemplate redis,
        @Value("${notice.ingest.notifications:false}") boolean notificationsEnabled) {
        this.keywordService = keywordService;
        this.redis = redis;
        this.notificationsEnabled = notificationsEnabled;
    }

    @Transactional
    public AcceptedResponse accept(JsonNode body) {
        if (!notificationsEnabled) {
            throw new IllegalStateException("Notice keyword notifications are disabled");
        }
        List<Incoming> articles = parse(body);
        for (Incoming article : articles) {
            String key = PREFIX + article.id();
            String marker = UUID.randomUUID().toString();
            if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, marker, PENDING_TTL))) {
                if (DELIVERED.equals(redis.opsForValue().get(key))) {
                    continue;
                }
                // An overlapping request must retry if this transaction rolls back.
                throw new IllegalStateException("Notice keyword delivery is in progress");
            }
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_COMMITTED) {
                        redis.execute(COMMIT, List.of(key), marker, DELIVERED,
                            Long.toString(DEDUP_TTL.toSeconds()));
                    } else {
                        redis.execute(RELEASE, List.of(key), marker);
                    }
                }
            });
            keywordService.sendKeywordNotification(article.id(), article.boardId(), article.title());
        }
        return new AcceptedResponse(true);
    }

    private static List<Incoming> parse(JsonNode body) {
        if (body == null || !body.isObject() || body.size() != 1 || !body.has("articles")
            || !body.get("articles").isArray() || body.get("articles").size() > 100) {
            throw invalid();
        }
        Set<Integer> seen = new HashSet<>();
        java.util.ArrayList<Incoming> result = new java.util.ArrayList<>();
        for (JsonNode article : body.get("articles")) {
            if (!article.isObject() || article.size() != 3 || !article.has("id")
                || !article.has("boardId") || !article.has("title")) {
                throw invalid();
            }
            JsonNode id = article.get("id");
            JsonNode boardId = article.get("boardId");
            JsonNode title = article.get("title");
            if (!id.isIntegralNumber() || !id.canConvertToInt() || id.intValue() < SchoolNotice.FIRST_D1_ID
                || !seen.add(id.intValue()) || !boardId.isIntegralNumber() || !boardId.canConvertToInt()
                || !SchoolNotice.BOARD_IDS.contains(boardId.intValue()) || !title.isTextual()
                || title.textValue().isBlank() || title.textValue().length() > 255) {
                throw invalid();
            }
            result.add(new Incoming(id.intValue(), boardId.intValue(), title.textValue()));
        }
        return result;
    }

    private static CustomException invalid() {
        return CustomException.of(INVALID_REQUEST_BODY);
    }

    private record Incoming(int id, int boardId, String title) { }

    public record AcceptedResponse(boolean accepted) { }
}
