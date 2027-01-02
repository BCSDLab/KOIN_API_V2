package in.koreatech.koin.domain.organization.controller;

import static in.koreatech.koin.domain.user.model.UserType.COUNCIL;
import static in.koreatech.koin.domain.user.model.UserType.GENERAL;
import static in.koreatech.koin.domain.user.model.UserType.STUDENT;
import static in.koreatech.koin.global.code.ApiResponseCode.FORBIDDEN_LOST_ITEM_PICKUP_SETTINGS;
import static in.koreatech.koin.global.code.ApiResponseCode.FORBIDDEN_USER_TYPE;
import static in.koreatech.koin.global.code.ApiResponseCode.INVALID_CSRF_TOKEN;
import static in.koreatech.koin.global.code.ApiResponseCode.INVALID_REQUEST_BODY;
import static in.koreatech.koin.global.code.ApiResponseCode.OK;
import static in.koreatech.koin.global.code.ApiResponseCode.UNAUTHORIZED_USER;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import in.koreatech.koin.domain.organization.dto.LostItemPickupSettingsRequest;
import in.koreatech.koin.domain.organization.dto.LostItemPickupSettingsResponse;
import in.koreatech.koin.global.auth.Auth;
import in.koreatech.koin.global.code.ApiResponseCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "(Normal) Lost Item Pickup: 분실물 수령 안내 설정")
@SecurityRequirement(name = "Jwt Authentication")
@RequestMapping("/users/me/lost-item-pickup")
public interface LostItemPickupSettingsApi {

    @ApiResponseCodes({OK, UNAUTHORIZED_USER, FORBIDDEN_USER_TYPE, FORBIDDEN_LOST_ITEM_PICKUP_SETTINGS})
    @Operation(summary = "내 단체의 분실물 수령 안내 설정 조회", description = "신규 단체의 표시 여부는 꺼짐이고 안내 항목은 null입니다.")
    @GetMapping
    ResponseEntity<LostItemPickupSettingsResponse> getSettings(@Auth(permit = {GENERAL, STUDENT, COUNCIL}) Integer userId);

    @ApiResponseCodes({OK, INVALID_REQUEST_BODY, UNAUTHORIZED_USER, FORBIDDEN_USER_TYPE,
        FORBIDDEN_LOST_ITEM_PICKUP_SETTINGS, INVALID_CSRF_TOKEN})
    @Operation(summary = "내 단체의 분실물 수령 안내 설정 저장", description = """
        - 표시 여부와 안내를 모두 저장합니다. 표시하는 경우 수령 장소와 수령 가능 시간이 필수입니다.
        - 표시를 끄더라도 함께 보낸 안내 문구는 저장됩니다. 생략하거나 공백으로 입력한 항목은 null로 저장됩니다.
        """)
    @PutMapping
    ResponseEntity<LostItemPickupSettingsResponse> updateSettings(
        @Auth(permit = {GENERAL, STUDENT, COUNCIL}) Integer userId,
        @RequestBody @Valid LostItemPickupSettingsRequest request
    );
}
