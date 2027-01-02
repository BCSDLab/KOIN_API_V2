package in.koreatech.koin.unit.domain.community.article.ingest;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import in.koreatech.koin.domain.community.article.ingest.NoticeIngestController;
import in.koreatech.koin.domain.community.article.ingest.NoticeIngestService;
import in.koreatech.koin.domain.community.article.ingest.NoticeIngestTokenInterceptor;
import in.koreatech.koin.domain.community.article.ingest.NoticeKeywordBatchService;
import in.koreatech.koin.global.exception.CustomException;
import jakarta.servlet.http.Cookie;

class NoticeIngestTest {

    @Test
    void keywordBatchRouteRequiresServiceTokenEvenForEmptyHealthRequest() throws Exception {
        String token = "ab".repeat(32);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(UTF_8)));
        var batch = mock(NoticeKeywordBatchService.class);
        when(batch.accept(any())).thenReturn(new NoticeKeywordBatchService.AcceptedResponse(true));
        var mvc = MockMvcBuilders.standaloneSetup(new NoticeIngestController(mock(NoticeIngestService.class), batch))
            .addInterceptors(new NoticeIngestTokenInterceptor(digest)).build();

        assertThatThrownBy(() -> mvc.perform(post("/internal/notice-batch/keywords")
            .contentType(MediaType.APPLICATION_JSON).content("{\"articles\":[]}")))
            .hasCauseInstanceOf(CustomException.class);
        verifyNoInteractions(batch);

        mvc.perform(post("/internal/notice-batch/keywords").header("X-Koin-Service-Token", token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"articles\":[]}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.accepted").value(true));
        verify(batch).accept(any());
    }

    @Test
    void 서비스_키만_허용하고_다른_로그인_수단이나_공개_검증값은_거부한다() throws Exception {
        String token = "ab".repeat(32);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(UTF_8)));
        var interceptor = new NoticeIngestTokenInterceptor(digest);
        var response = new MockHttpServletResponse();
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer user-jwt");
        request.setCookies(new Cookie("access_token", "user-cookie"));
        assertThatThrownBy(() -> interceptor.preHandle(request, response, null)).isInstanceOf(CustomException.class);
        for (String wrong : List.of(digest, token + "\n", "c".repeat(64))) {
            var invalid = new MockHttpServletRequest();
            invalid.addHeader("X-Koin-Service-Token", wrong);
            assertThatThrownBy(() -> interceptor.preHandle(invalid, response, null)).isInstanceOf(CustomException.class);
        }
        request.addHeader("X-Koin-Service-Token", token);
        assertThat(interceptor.preHandle(request, response, null)).isTrue();
        for (String config : List.of("", "invalid", digest.toUpperCase())) {
            assertThatThrownBy(() -> new NoticeIngestTokenInterceptor(config).preHandle(request, response, null))
                .isInstanceOf(CustomException.class);
        }
    }
}
