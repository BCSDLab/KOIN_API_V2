package in.koreatech.koin.domain.community.article.service;

import java.net.URI;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import in.koreatech.koin.infrastructure.s3.client.S3ClientWrapper;

@Component
public class ArticleContentResolver {

    private static final String LEGACY_HOST = "static.koreatech.in";
    private static final Pattern LEGACY_CONTENT_URL = Pattern.compile(
        "https://" + Pattern.quote(LEGACY_HOST) + "/articles/content/board_[0-9]+/[A-Za-z0-9_-]+\\.txt"
    );

    private final S3ClientWrapper s3Client;
    private final boolean useLegacyHost;

    public ArticleContentResolver(S3ClientWrapper s3Client) {
        this.s3Client = s3Client;
        this.useLegacyHost = !LEGACY_HOST.equalsIgnoreCase(URI.create(s3Client.getDomainUrlPrefix()).getHost());
    }

    public String resolve(String content) {
        if (content == null) {
            return null;
        }
        String url = content.trim();
        if (s3Client.isCustomDomainUrl(url)) {
            return s3Client.getContentFromCustomDomainUrl(url);
        }
        // 이전에 저장된 본문만 허용한다. 디코딩이나 경로 정규화 전에 URL 전체를 검사한다.
        if (useLegacyHost && LEGACY_CONTENT_URL.matcher(url).matches()) {
            return s3Client.getContentFromUrl(url);
        }
        return content;
    }
}
