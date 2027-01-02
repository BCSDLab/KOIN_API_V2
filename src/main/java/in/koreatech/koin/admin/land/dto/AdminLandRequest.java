package in.koreatech.koin.admin.land.dto;

import static com.fasterxml.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.util.List;

import com.fasterxml.jackson.databind.annotation.JsonNaming;

import in.koreatech.koin.domain.land.model.Land;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@JsonNaming(SnakeCaseStrategy.class)
public record AdminLandRequest(
    @Schema(description = "이름", example = "금실타운", requiredMode = REQUIRED)
    @NotBlank(message = "방이름은 필수입니다.")
    @Size(max = 255, message = "방이름의 최대 길이는 255자입니다.")
    String name,

    @Schema(description = "이름", example = "금실타운")
    @Size(max = 50, message = "방이름의 최대 길이는 50자입니다.")
    String internalName,

    @Schema(description = "크기 - 비워 보내면 비워짐", example = "9.0")
    Double size,

    @Schema(description = "종류 - 최대 20자, 비워 보내면 비워짐", example = "원룸")
    @Size(max = 20, message = "방종류의 최대 길이는 20자입니다.")
    String roomType,

    @Schema(description = "위도 - 국내 범위(33~39)", example = "36.766205", requiredMode = REQUIRED)
    @NotNull(message = "위도는 필수입니다.")
    @DecimalMin(value = "33.0", message = "위도는 33 이상이어야 합니다.")
    @DecimalMax(value = "39.0", message = "위도는 39 이하여야 합니다.")
    Double latitude,

    @Schema(description = "경도 - 국내 범위(124~132)", example = "127.284638", requiredMode = REQUIRED)
    @NotNull(message = "경도는 필수입니다.")
    @DecimalMin(value = "124.0", message = "경도는 124 이상이어야 합니다.")
    @DecimalMax(value = "132.0", message = "경도는 132 이하여야 합니다.")
    Double longitude,

    @Schema(description = "전화번호 - 정규식 `^[0-9]{3}-[0-9]{3,4}-[0-9]{4}$` 을 만족해야함, null로 보내면 비워짐", example = "041-111-1111")
    @Pattern(regexp = "^[0-9]{3}-[0-9]{3,4}-[0-9]{4}$", message = "전화번호의 형식이 올바르지 않습니다.")
    String phone,

    @Schema(description = "이미지 url 리스트 - 빈 리스트로 보내면 비워짐, 비어 있는 주소는 넣을 수 없음")
    List<@NotBlank(message = "이미지 주소는 비어 있을 수 없습니다.") String> imageUrls,

    @Schema(description = "주소 - 최대 65535자", example = "충청남도 천안시 동남구 병천면", requiredMode = REQUIRED)
    @NotBlank(message = "주소는 필수입니다.")
    @Size(max = 65535, message = "주소의 최대 길이는 65535자입니다.")
    String address,

    @Schema(description = "월세 매물 여부 - 학생 목록의 월세 배지, 등록 시 null이면 false, 수정 시 null이면 기존 값 유지", example = "true")
    Boolean isMonthlyAvailable,

    @Schema(description = "전세 매물 여부 - 학생 목록의 전세 배지, 등록 시 null이면 false, 수정 시 null이면 기존 값 유지", example = "false")
    Boolean isCharterAvailable
) {
    public Land toLand() {
        return Land.builder()
            .name(name)
            .internalName(Land.toInternalName(name))
            .size(toStringOrNull(size))
            .roomType(roomType)
            .latitude(String.valueOf(latitude))
            .longitude(String.valueOf(longitude))
            .phone(phone)
            .imageUrls(imageUrls)
            .address(address)
            .isMonthlyAvailable(Boolean.TRUE.equals(isMonthlyAvailable))
            .isCharterAvailable(Boolean.TRUE.equals(isCharterAvailable))
            .build();
    }

    private static String toStringOrNull(Double value) {
        if (value == null) {
            return null;
        }
        return String.valueOf(value);
    }
}

