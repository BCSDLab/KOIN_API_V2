package in.koreatech.koin.global.config;

import java.util.Map;

import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.stereotype.Component;

import in.koreatech.koin.domain.translation.dto.TranslationResponse;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;

@Component
public class TranslationOpenApiCustomizer implements GlobalOpenApiCustomizer {
    @Override
    public void customise(OpenAPI openApi) {
        if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
            return;
        }
        Map<String, Schema> schemas = openApi.getComponents().getSchemas();
        schemas.forEach((name, schema) -> {
            if (!name.startsWith("TranslationResponse") && !name.startsWith(TranslationResponse.class.getName())) {
                return;
            }
            Schema<?> reason = (Schema<?>)schema.getProperties().get("reason_code");
            // OpenAPI 3.0 enum은 nullable 선언과 함께 실제 null 항목도 필요하다.
            if (reason.getEnum() != null && !reason.getEnum().contains(null)) {
                reason.addEnumItemObject(null);
            }
            Schema<?> data = (Schema<?>)schema.getProperties().get("data");
            if (data.getAdditionalProperties() != null) {
                // 결과 GET의 Map 값은 문자열·배열·null 등 원래 POST의 필드 타입이다.
                data.setAdditionalProperties(true);
            } else if (data.get$ref() != null) {
                String schemaName = data.get$ref().substring(data.get$ref().lastIndexOf('/') + 1);
                Schema<?> referenced = schemas.get(schemaName);
                if (referenced != null) {
                    Schema<?> nullableData = Json.mapper().convertValue(referenced, Schema.class);
                    nullableData.setNullable(true);
                    nullableData.setDescription("SUCCESS인 경우 전체 번역 결과, 나머지 상태는 null");
                    schema.addProperty("data", nullableData);
                }
            }
        });
    }
}
