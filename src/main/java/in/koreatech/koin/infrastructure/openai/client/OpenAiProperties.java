package in.koreatech.koin.infrastructure.openai.client;

import java.net.URI;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import in.koreatech.koin.global.exception.custom.KoinIllegalStateException;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "openai")
public class OpenAiProperties {
    private String apiKey = "";
    private String apiBaseUrl = "https://api.openai.com/v1";

    @PostConstruct
    public void validate() {
        if (!StringUtils.hasText(apiKey)) {
            return;
        }
        URI uri = URI.create(apiBaseUrl);
        if (!"https".equals(uri.getScheme()) || !"api.openai.com".equals(uri.getHost())
            || (uri.getPort() != -1 && uri.getPort() != 443) || uri.getUserInfo() != null
            || uri.getQuery() != null || uri.getFragment() != null
            || !("/v1".equals(uri.getPath()) || "/v1/".equals(uri.getPath()))) {
            throw new KoinIllegalStateException("OpenAI API base URL 설정이 올바르지 않습니다.");
        }
    }
}
