package in.koreatech.koin.unit.domain.translation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import in.koreatech.koin.domain.language.model.SupportedLanguage;
import in.koreatech.koin.domain.translation.dto.TranslationRequest;
import in.koreatech.koin.domain.translation.model.StoredTranslation;
import in.koreatech.koin.domain.translation.model.TranslationResource;
import in.koreatech.koin.domain.translation.model.TranslationStatus;
import in.koreatech.koin.domain.translation.model.TranslationType;
import in.koreatech.koin.domain.translation.service.TranslationAiClient;
import in.koreatech.koin.domain.translation.service.TranslationCapacity;
import in.koreatech.koin.domain.translation.service.TranslationProperties;
import in.koreatech.koin.domain.translation.service.TranslationService;
import in.koreatech.koin.domain.translation.service.TranslationSource;
import in.koreatech.koin.domain.translation.service.TranslationSourceReader;
import in.koreatech.koin.domain.translation.service.TranslationStore;

class TranslationServiceTest {
    @Test
    void 무효화되지_않은_이전_프롬프트_후보가_반복_조회되어도_현재_버전의_작업을_조회한다() {
        var reader = mock(TranslationSourceReader.class);
        var store = mock(TranslationStore.class);
        var ai = mock(TranslationAiClient.class);
        var properties = new TranslationProperties();
        properties.setEnabled(true);
        var clock = Clock.systemUTC();
        var service = new TranslationService(reader, store, ai, new TranslationCapacity(properties, clock),
            properties, new ObjectMapper(), clock);
        var resource = TranslationResource.article(TranslationType.ARTICLE_CONTENT, 17);
        var texts = Map.of("content", "안녕하세요");
        var source = TranslationSource.of(resource, Map.of("content", "안녕하세요"), texts, null);
        var now = LocalDateTime.now(clock);
        var previous = new StoredTranslation("previous", resource, source.version(), "en-US",
            properties.getModel(), "v2", TranslationStatus.SUCCESS, "{\"content\":\"Hello\"}", null,
            null, null, now.plusDays(1));
        var pending = new StoredTranslation("current", resource, source.version(), "en-US",
            properties.getModel(), properties.getPromptVersion(), TranslationStatus.PENDING, null, null,
            now.plusMinutes(1), null, now.plusDays(1));
        when(reader.load(resource, null)).thenReturn(source);
        when(store.findReusableSuccess(resource, source.version(), SupportedLanguage.ENGLISH,
            properties.getModel(), properties.getPromptVersion()))
            .thenReturn(Optional.of(previous), Optional.of(previous), Optional.empty());
        when(store.claim(resource, source.version(), SupportedLanguage.ENGLISH,
            properties.getModel(), properties.getPromptVersion())).thenReturn(new TranslationStore.Claim(pending, null));

        var response = service.translate(resource, new TranslationRequest("en-US", source.version()), null);

        assertThat(response.status()).isEqualTo("PENDING");
        assertThat(response.translationId()).isEqualTo("current");
        verify(store, times(2)).findReusableSuccess(resource, source.version(), SupportedLanguage.ENGLISH,
            properties.getModel(), properties.getPromptVersion());
        verify(store, never()).invalidateSuccess(anyString(), anyString());
        verifyNoInteractions(ai);
    }
}
