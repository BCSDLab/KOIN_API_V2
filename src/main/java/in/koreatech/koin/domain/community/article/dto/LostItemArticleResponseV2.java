package in.koreatech.koin.domain.community.article.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.NOT_REQUIRED;
import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.annotation.JsonProperty;

import in.koreatech.koin.domain.translation.service.TranslationSourceFields;
import in.koreatech.koin.domain.translation.service.TranslationSourceVersion;

import in.koreatech.koin.domain.community.article.model.Article;
import in.koreatech.koin.domain.community.article.model.LostItemArticle;
import in.koreatech.koin.domain.community.article.model.LostItemImage;
import in.koreatech.koin.domain.organization.model.Organization;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonNaming(value = SnakeCaseStrategy.class)
public record LostItemArticleResponseV2(
    @Schema(description = "게시글 id", example = "17368", requiredMode = REQUIRED)
    Integer id,

    @Schema(description = "게시판 id", example = "14", requiredMode = REQUIRED)
    Integer boardId,

    @Schema(description = "게시글 타입", example = "LOST", requiredMode = NOT_REQUIRED)
    String type,

    @Schema(description = "분실물 종류", example = "신분증", requiredMode = REQUIRED)
    String category,

    @Schema(description = "습득 장소", example = "학생회관 앞", requiredMode = REQUIRED)
    String foundPlace,

    @Schema(description = "습득 날짜", example = "2025-01-01", requiredMode = REQUIRED)
    LocalDate foundDate,

    @Schema(description = "본문", example = "학생회관 앞 계단에 …")
    String content,

    @Schema(description = "작성자", example = "총학생회", requiredMode = REQUIRED)
    String author,

    @Schema(description = "단체 정보 (일반 유저인 경우 null)", requiredMode = NOT_REQUIRED)
    InnerOrganizationResponse organization,

    @Schema(description = "작성자 단체의 수령 안내. 미등록 단체이거나 표시가 꺼져 있으면 null", nullable = true)
    InnerPickupGuideResponse pickupGuide,

    @Schema(description = "내 게시글 여부", example = "true", requiredMode = NOT_REQUIRED)
    Boolean isMine,

    @Schema(description = "분실물 게시글 찾음 상태 여부", example = "false", requiredMode = REQUIRED)
    Boolean isFound,

    @Schema(description = "분실물 사진")
    List<InnerLostItemImageResponse> images,

    @Schema(description = "이전글 id", example = "17367")
    Integer prevId,

    @Schema(description = "다음글 id", example = "17369")
    Integer nextId,

    @Schema(description = "등록일", example = "2025-01-10", requiredMode = REQUIRED)
    LocalDate registeredAt,

    @Schema(description = "수정일", example = "2025-01-10 16:53:22", requiredMode = REQUIRED)
    LocalDateTime updatedAt
) {
    @JsonProperty("translation_source_version")
    @Schema(description = "현재 번역 대상 필드의 버전. 번역 요청의 expected_source_version에 그대로 전달합니다.", nullable = true)
    public String getTranslationSourceVersion() {
        return TranslationSourceVersion.of(TranslationSourceFields.lostItem(foundPlace, content));
    }


    public static LostItemArticleResponseV2 of(Article article, Boolean isMine, Organization organization) {
        LostItemArticle lostItemArticle = article.getLostItemArticle();

        return new LostItemArticleResponseV2(
            article.getId(),
            article.getBoard().getId(),
            lostItemArticle.getType(),
            lostItemArticle.getCategory(),
            lostItemArticle.getFoundPlace(),
            lostItemArticle.getFoundDate(),
            article.getContent(),
            article.getAuthor(),
            organization != null ? InnerOrganizationResponse.from(organization) : null,
            organization != null && organization.isLostItemPickupEnabled()
                ? InnerPickupGuideResponse.from(organization) : null,
            isMine,
            lostItemArticle.getIsFound(),
            lostItemArticle.getImages().stream()
                .filter(image -> !image.getIsDeleted())
                .map(InnerLostItemImageResponse::from)
                .toList(),
            article.getPrevId(),
            article.getNextId(),
            article.getRegisteredAt(),
            article.getUpdatedAt()
        );
    }

    @JsonNaming(value = SnakeCaseStrategy.class)
    public record InnerOrganizationResponse(
        @Schema(description = "단체명", example = "총학생회", requiredMode = REQUIRED)
        String name,

        @Schema(description = "방문 장소", example = "학생회관 320호 총학생회 사무실로 방문", requiredMode = REQUIRED)
        String location
    ) {
        public static InnerOrganizationResponse from(Organization organization) {
            return new InnerOrganizationResponse(
                organization.getName(),
                organization.getLocation()
            );
        }
    }

    @JsonNaming(value = SnakeCaseStrategy.class)
    public record InnerPickupGuideResponse(
        @Schema(description = "수령 장소", example = "학생회관 320호")
        String pickupLocation,

        @Schema(description = "수령 가능 시간", example = "평일 09:00~16:00")
        String pickupHours,

        @Schema(description = "추가 안내", nullable = true, example = "학생증을 지참해 주세요.")
        String additionalNote
    ) {
        private static InnerPickupGuideResponse from(Organization organization) {
            return new InnerPickupGuideResponse(
                organization.getLostItemPickupLocation(),
                organization.getLostItemPickupHours(),
                organization.getLostItemPickupAdditionalNote()
            );
        }
    }

    @JsonNaming(value = SnakeCaseStrategy.class)
    public record InnerLostItemImageResponse(
        @Schema(description = "분실물 이미지 id", example = "1", requiredMode = REQUIRED)
        Integer id,

        @Schema(description = "이미지 Url", example = "https://api.koreatech.in/image.jpg", requiredMode = REQUIRED)
        String imageUrl
    ) {
        public static InnerLostItemImageResponse from(LostItemImage lostItemImage) {
            return new InnerLostItemImageResponse(
                lostItemImage.getId(),
                lostItemImage.getImageUrl()
            );
        }
    }
}
