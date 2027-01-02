package in.koreatech.koin.domain.organization.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import in.koreatech.koin.domain.organization.model.Organization;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonNaming(SnakeCaseStrategy.class)
public record LostItemPickupSettingsResponse(
    @Schema(description = "분실물 수령 안내 표시 여부", example = "false")
    boolean enabled,

    @Schema(description = "수령 장소", nullable = true, example = "학생회관 320호")
    String pickupLocation,

    @Schema(description = "수령 가능 시간", nullable = true, example = "평일 09:00~16:00")
    String pickupHours,

    @Schema(description = "추가 안내", nullable = true, example = "학생증을 지참해 주세요.")
    String additionalNote
) {
    public static LostItemPickupSettingsResponse from(Organization organization) {
        return new LostItemPickupSettingsResponse(
            organization.isLostItemPickupEnabled(),
            organization.getLostItemPickupLocation(),
            organization.getLostItemPickupHours(),
            organization.getLostItemPickupAdditionalNote()
        );
    }
}
