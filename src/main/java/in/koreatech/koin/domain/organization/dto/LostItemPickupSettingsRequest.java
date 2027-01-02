package in.koreatech.koin.domain.organization.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@JsonNaming(SnakeCaseStrategy.class)
public record LostItemPickupSettingsRequest(
    @Schema(description = "분실물 수령 안내 표시 여부", example = "true", requiredMode = REQUIRED)
    @NotNull
    Boolean enabled,

    @Schema(description = "수령 장소. 표시하는 경우 필수입니다.", example = "학생회관 320호")
    @Size(max = 255)
    String pickupLocation,

    @Schema(description = "수령 가능 시간. 표시하는 경우 필수입니다.", example = "평일 09:00~16:00")
    @Size(max = 255)
    String pickupHours,

    @Schema(description = "추가 안내", example = "학생증을 지참해 주세요.")
    @Size(max = 1000)
    String additionalNote
) {
}
