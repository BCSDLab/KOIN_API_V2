package in.koreatech.koin.domain.translation.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.ByteArrayInputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;

import in.koreatech.koin.global.exception.CustomException;

class D1NoticeArticleClientTest {
    private final HttpClient http = mock(HttpClient.class);
    private final D1NoticeArticleClient client = new D1NoticeArticleClient(http, new ObjectMapper());

    @Test
    void fixedPublicHostAndMatchingSchoolIdentityRequired() throws Exception {
        HttpResponse<java.io.InputStream> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(new ByteArrayInputStream("""
            {"id":1000000000,"board_id":5,"content":"<p>공지</p>","ai_summary":{"status":"PENDING","items":[]}}
            """.getBytes(StandardCharsets.UTF_8)));
        doReturn(response).when(http).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        assertThat(client.get(1_000_000_000).path("content").asText()).isEqualTo("<p>공지</p>");
        var requests = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(requests.capture(), any(HttpResponse.BodyHandler.class));
        assertThat(requests.getValue().uri().toString()).isEqualTo("https://api.koreatech.in/v2/articles/1000000000");
        assertThat(requests.getValue().timeout()).isPresent();
        assertThatThrownBy(() -> client.get(5)).isInstanceOf(CustomException.class);
    }

    @Test
    void redirectsAreRejectedRatherThanFollowed() throws Exception {
        HttpResponse<java.io.InputStream> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(302);
        when(response.body()).thenReturn(new ByteArrayInputStream(new byte[0]));
        doReturn(response).when(http).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        assertThatThrownBy(() -> client.get(1_000_000_000)).isInstanceOf(IllegalStateException.class);
        verify(http, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }
}
