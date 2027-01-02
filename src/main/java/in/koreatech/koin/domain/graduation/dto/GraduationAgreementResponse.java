package in.koreatech.koin.domain.graduation.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record GraduationAgreementResponse(
    @Schema(description = "졸업학점 계산 동의 및 초기화 완료 여부", example = "false") boolean agreed
) {
}
