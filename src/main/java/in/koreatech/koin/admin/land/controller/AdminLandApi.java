package in.koreatech.koin.admin.land.controller;

import static in.koreatech.koin.admin.history.enums.DomainType.LANDS;
import static in.koreatech.koin.domain.user.model.UserType.ADMIN;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import in.koreatech.koin.admin.history.aop.AdminActivityLogging;
import in.koreatech.koin.admin.land.dto.AdminLandRequest;
import in.koreatech.koin.admin.land.dto.AdminLandResponse;
import in.koreatech.koin.admin.land.dto.AdminLandsResponse;
import in.koreatech.koin.global.auth.Auth;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "(Admin) AdminLand: 복덕방", description = "관리자 권한으로 복덕방 정보를 관리한다")
public interface AdminLandApi {

    @ApiResponses(
        value = {
            @ApiResponse(responseCode = "200"),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(hidden = true))),
        }
    )
    @Operation(summary = "복덕방 목록 조회")
    @SecurityRequirement(name = "Jwt Authentication")
    @GetMapping("/admin/lands")
    ResponseEntity<AdminLandsResponse> getLands(
        @RequestParam(name = "page", defaultValue = "1") Integer page,
        @RequestParam(name = "limit", defaultValue = "10", required = false) Integer limit,
        @RequestParam(name = "is_deleted", defaultValue = "false") Boolean isDeleted,
        @Auth(permit = {ADMIN}) Integer adminId
    );

    @ApiResponses(
        value = {
            @ApiResponse(responseCode = "201"),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(hidden = true))),
        }
    )
    @Operation(summary = "복덕방 생성", description = "방이름·주소·위도·경도 필수")
    @SecurityRequirement(name = "Jwt Authentication")
    @PostMapping("/admin/lands")
    @AdminActivityLogging(domain = LANDS)
    ResponseEntity<AdminLandsResponse> postLands(
        @RequestBody @Valid AdminLandRequest adminLandRequest,
        @Auth(permit = {ADMIN}) Integer adminId
    );

    @ApiResponses(
        value = {
            @ApiResponse(responseCode = "201"),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(hidden = true))),
        }
    )
    @Operation(summary = "복덕방 삭제")
    @SecurityRequirement(name = "Jwt Authentication")
    @DeleteMapping("/admin/lands/{id}")
    @AdminActivityLogging(domain = LANDS, domainIdParam = "id")
    ResponseEntity<Void> deleteLand(
        @PathVariable("id") Integer id,
        @Auth(permit = {ADMIN}) Integer adminId
    );

    @ApiResponses(
        value = {
            @ApiResponse(responseCode = "200"),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(hidden = true))),
        }
    )
    @Operation(summary = "복덕방 조회")
    @SecurityRequirement(name = "Jwt Authentication")
    @GetMapping("/admin/lands/{id}")
    ResponseEntity<AdminLandResponse> getLand(
        @PathVariable("id") Integer id,
        @Auth(permit = {ADMIN}) Integer adminId
    );

    @ApiResponses(
        value = {
            @ApiResponse(responseCode = "200"),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(hidden = true))),
        }
    )
    @Operation(
        summary = "복덕방 수정",
        description = "방이름·주소·위도·경도 필수. 방 종류·크기·전화번호·사진은 null·빈 리스트면 비웁니다. "
            + "월세·전세 가능 여부는 null이면 기존 값을 유지합니다. 설명·층수·가격·옵션은 수정하지 않습니다."
    )
    @SecurityRequirement(name = "Jwt Authentication")
    @PutMapping("/admin/lands/{id}")
    @AdminActivityLogging(domain = LANDS, domainIdParam = "id")
    ResponseEntity<Void> updateLand(
        @PathVariable("id") Integer id,
        @RequestBody @Valid AdminLandRequest request,
        @Auth(permit = {ADMIN}) Integer adminId
    );

    @ApiResponses(
        value = {
            @ApiResponse(responseCode = "200"),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(hidden = true))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(hidden = true))),
        }
    )
    @Operation(summary = "복덕방 삭제 취소")
    @SecurityRequirement(name = "Jwt Authentication")
    @PostMapping("/admin/lands/{id}/undelete")
    @AdminActivityLogging(domain = LANDS, domainIdParam = "id")
    ResponseEntity<Void> undeleteLand(
        @PathVariable("id") Integer id,
        @Auth(permit = {ADMIN}) Integer adminId
    );
}
