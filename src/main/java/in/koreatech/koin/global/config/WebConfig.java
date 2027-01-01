package in.koreatech.koin.global.config;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.ListIterator;

import org.springframework.context.annotation.Configuration;
import org.springframework.format.FormatterRegistry;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import in.koreatech.koin.domain.dining.auth.DiningReportBotInterceptor;
import in.koreatech.koin.domain.community.article.ingest.NoticeIngestTokenInterceptor;
import in.koreatech.koin.global.auth.AuthArgumentResolver;
import in.koreatech.koin.global.auth.ExtractAuthenticationInterceptor;
import in.koreatech.koin.global.auth.UserIdArgumentResolver;
import in.koreatech.koin.global.auth.WebCookieAuthenticationInterceptor;
import in.koreatech.koin.domain.notification.controller.NotificationSubscribeTypeConverter;
import in.koreatech.koin.infrastructure.s3.convertor.ImageUploadDomainEnumConverter;
import in.koreatech.koin.global.host.ServerURLArgumentResolver;
import in.koreatech.koin.global.host.ServerURLInterceptor;
import in.koreatech.koin.global.ipaddress.IpAddressArgumentResolver;
import in.koreatech.koin.global.ipaddress.IpAddressInterceptor;
import in.koreatech.koin.admin.abtest.useragent.UserAgentArgumentResolver;
import in.koreatech.koin.domain.bus.converter.BusStationEnumConverter;
import in.koreatech.koin.domain.bus.converter.BusTypeEnumConverter;
import in.koreatech.koin.domain.shop.dto.shop.ShopsFilterCriteriaConverter;
import lombok.RequiredArgsConstructor;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final DiningReportBotInterceptor diningReportBotInterceptor;
    private final NoticeIngestTokenInterceptor noticeIngestTokenInterceptor;
    private final ExtractAuthenticationInterceptor extractAuthenticationInterceptor;
    private final WebCookieAuthenticationInterceptor webCookieAuthenticationInterceptor;
    private final IpAddressArgumentResolver ipAddressArgumentResolver;
    private final ServerURLInterceptor serverURLInterceptor;

    private final AuthArgumentResolver authArgumentResolver;
    private final IpAddressInterceptor ipAddressInterceptor;
    private final ServerURLArgumentResolver serverURLArgumentResolver;
    private final UserIdArgumentResolver userIdArgumentResolver;
    private final UserAgentArgumentResolver userAgentArgumentResolver;

    private final CorsProperties corsProperties;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(diningReportBotInterceptor)
            .addPathPatterns("/internal/dining/soldout-reports", "/internal/dining/soldout-reports/**")
            .order(-1);
        registry.addInterceptor(noticeIngestTokenInterceptor)
            .addPathPatterns("/internal/notice-batch/**")
            .order(-1);
        registry.addInterceptor(extractAuthenticationInterceptor)
            .addPathPatterns("/**")
            .excludePathPatterns("/v2/web/auth/**", "/internal/dining/soldout-reports",
                "/internal/dining/soldout-reports/**", "/internal/notice-batch/**")
            .order(0);
        registry.addInterceptor(webCookieAuthenticationInterceptor)
            .addPathPatterns("/**")
            .excludePathPatterns("/v2/users/login", "/user/login", "/user/refresh", "/user/logout",
                "/student/login", "/owner/login", "/coop/login", "/admin/user/login",
                "/internal/dining/soldout-reports", "/internal/dining/soldout-reports/**",
                "/internal/notice-batch/**")
            .order(1);
        registry.addInterceptor(ipAddressInterceptor)
            .addPathPatterns("/**")
            .order(2);
        registry.addInterceptor(serverURLInterceptor)
            .addPathPatterns("/**")
            .order(3);
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(authArgumentResolver);
        resolvers.add(ipAddressArgumentResolver);
        resolvers.add(serverURLArgumentResolver);
        resolvers.add(userIdArgumentResolver);
        resolvers.add(userAgentArgumentResolver);
    }

    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(new BusTypeEnumConverter());
        registry.addConverter(new BusStationEnumConverter());
        registry.addConverter(new ImageUploadDomainEnumConverter());
        registry.addConverter(new NotificationSubscribeTypeConverter());
        registry.addConverter(new ShopsFilterCriteriaConverter());
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
            .allowedOrigins(corsProperties.allowedOrigins().toArray(new String[0]))
            .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH")
            .allowedHeaders("*")
            .allowCredentials(true)
            .maxAge(3600);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/static/**")
            .addResourceLocations("classpath:/static/");
    }

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        ListIterator<HttpMessageConverter<?>> iterator = converters.listIterator();
        while (iterator.hasNext()) {
            HttpMessageConverter<?> converter = iterator.next();
            if (!(converter instanceof MappingJackson2HttpMessageConverter jacksonConverter)) {
                continue;
            }
            if (converter.getClass() != MappingJackson2HttpMessageConverter.class) {
                throw new IllegalStateException(
                    "Unsupported MappingJackson2HttpMessageConverter subclass: "
                        + converter.getClass().getName()
                );
            }

            ObjectMapper strictObjectMapper = jacksonConverter.getObjectMapper().copy();
            strictObjectMapper.enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());

            MappingJackson2HttpMessageConverter strictConverter =
                new MappingJackson2HttpMessageConverter(strictObjectMapper);
            strictConverter.setSupportedMediaTypes(jacksonConverter.getSupportedMediaTypes());
            strictConverter.setDefaultCharset(jacksonConverter.getDefaultCharset());
            iterator.set(strictConverter);
        }
    }
}
