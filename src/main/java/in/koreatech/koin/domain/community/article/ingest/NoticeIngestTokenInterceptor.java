package in.koreatech.koin.domain.community.article.ingest;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import in.koreatech.koin.global.code.ApiResponseCode;
import in.koreatech.koin.global.exception.CustomException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class NoticeIngestTokenInterceptor implements HandlerInterceptor {

    private final String tokenSha256;

    public NoticeIngestTokenInterceptor(@Value("${notice.ingest.token-sha256:}") String tokenSha256) {
        this.tokenSha256 = tokenSha256;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String token = request.getHeader("X-Koin-Service-Token");
        if (token == null || !token.matches("[0-9a-f]{64}") || !tokenSha256.matches("[0-9a-f]{64}")) {
            throw CustomException.of(ApiResponseCode.BOT_AUTHENTICATION_FAILED);
        }
        try {
            byte[] expected = HexFormat.of().parseHex(tokenSha256);
            byte[] actual = MessageDigest.getInstance("SHA-256").digest(token.getBytes(UTF_8));
            if (!MessageDigest.isEqual(expected, actual)) {
                throw CustomException.of(ApiResponseCode.BOT_AUTHENTICATION_FAILED);
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
        return true;
    }
}
