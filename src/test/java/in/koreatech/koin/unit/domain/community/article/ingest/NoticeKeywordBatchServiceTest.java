package in.koreatech.koin.unit.domain.community.article.ingest;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.fasterxml.jackson.databind.ObjectMapper;

import in.koreatech.koin.domain.community.article.ingest.NoticeKeywordBatchService;
import in.koreatech.koin.domain.community.keyword.service.KeywordService;
import in.koreatech.koin.global.exception.CustomException;

class NoticeKeywordBatchServiceTest {
    private final ObjectMapper json = new ObjectMapper();
    private final KeywordService keywords = mock(KeywordService.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final NoticeKeywordBatchService service = new NoticeKeywordBatchService(keywords, redis, true);

    @AfterEach
    void clearTransaction() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void emptyHealthRequestDoesNotWriteOrNotify() throws Exception {
        assertThat(service.accept(json.readTree("{\"articles\":[]}")).accepted()).isTrue();
        verifyNoInteractions(redis, keywords);
        assertThatThrownBy(() -> new NoticeKeywordBatchService(keywords, redis, false)
            .accept(json.readTree("{\"articles\":[]}"))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsMalformedOrDuplicateBatchBeforeAnyRedisWrite() throws Exception {
        for (String request : new String[] {
            "{\"articles\":[{\"id\":999999999,\"boardId\":5,\"title\":\"title\"}]}",
            "{\"articles\":[{\"id\":1000000000,\"boardId\":9,\"title\":\"title\"}]}",
            "{\"articles\":[{\"id\":1000000000,\"boardId\":5,\"title\":\" \"}]}",
            "{\"articles\":[{\"id\":1000000000,\"boardId\":5,\"title\":\"title\"},"
                + "{\"id\":1000000000,\"boardId\":6,\"title\":\"title\"}]}"
        }) {
            assertThatThrownBy(() -> service.accept(json.readTree(request))).isInstanceOf(CustomException.class);
        }
        verifyNoInteractions(redis, keywords);
    }

    @Test
    void committedIdIsDeduplicatedAcrossRetries() throws Exception {
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(eq("notice:keyword:d1:1000000000"), anyString(), eq(Duration.ofMinutes(10))))
            .thenReturn(true, false);
        when(values.get("notice:keyword:d1:1000000000")).thenReturn("delivered");
        var request = json.readTree("{\"articles\":[{\"id\":1000000000,\"boardId\":5,\"title\":\"공지\"}]}");
        TransactionSynchronizationManager.initSynchronization();
        assertThat(service.accept(request).accepted()).isTrue();
        for (var sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
        }
        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.initSynchronization();
        service.accept(request);
        verify(keywords, times(1)).sendKeywordNotification(1_000_000_000, 5, "공지");
        verify(redis).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
            eq(java.util.List.of("notice:keyword:d1:1000000000")), anyString(), eq("delivered"),
            eq(Long.toString(Duration.ofDays(14).toSeconds())));
    }

    @Test
    void overlappingPendingDeliveryMustRetryRatherThanAcknowledge() throws Exception {
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(eq("notice:keyword:d1:1000000003"), anyString(), any(Duration.class)))
            .thenReturn(false);
        var request = json.readTree("{\"articles\":[{\"id\":1000000003,\"boardId\":5,\"title\":\"공지\"}]}");
        assertThatThrownBy(() -> service.accept(request)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(keywords);
    }

    @Test
    void rollbackReleasesClaimSoRetryCanNotify() throws Exception {
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(eq("notice:keyword:d1:1000000001"), anyString(), any(Duration.class)))
            .thenReturn(true, true);
        var request = json.readTree("{\"articles\":[{\"id\":1000000001,\"boardId\":6,\"title\":\"장학금\"}]}");
        TransactionSynchronizationManager.initSynchronization();
        service.accept(request);
        for (var sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        }
        verify(redis).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
            eq(java.util.List.of("notice:keyword:d1:1000000001")), anyString());
        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.initSynchronization();
        service.accept(request);
        verify(keywords, times(2)).sendKeywordNotification(1_000_000_001, 6, "장학금");
    }
}
