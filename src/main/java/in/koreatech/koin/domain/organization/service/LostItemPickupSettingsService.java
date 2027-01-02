package in.koreatech.koin.domain.organization.service;

import static in.koreatech.koin.global.code.ApiResponseCode.FORBIDDEN_LOST_ITEM_PICKUP_SETTINGS;
import static in.koreatech.koin.global.code.ApiResponseCode.INVALID_REQUEST_BODY;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.koreatech.koin.domain.organization.dto.LostItemPickupSettingsRequest;
import in.koreatech.koin.domain.organization.dto.LostItemPickupSettingsResponse;
import in.koreatech.koin.domain.organization.model.Organization;
import in.koreatech.koin.domain.organization.repository.OrganizationRepository;
import in.koreatech.koin.global.exception.CustomException;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LostItemPickupSettingsService {

    private final OrganizationRepository organizationRepository;

    public LostItemPickupSettingsResponse getSettings(Integer userId) {
        return LostItemPickupSettingsResponse.from(getActiveOrganization(userId));
    }

    @Transactional
    public LostItemPickupSettingsResponse updateSettings(Integer userId, LostItemPickupSettingsRequest request) {
        boolean enabled = request.enabled();
        String location = stripToNull(request.pickupLocation());
        String hours = stripToNull(request.pickupHours());
        String additionalNote = stripToNull(request.additionalNote());
        if (enabled && (location == null || hours == null)) {
            throw CustomException.of(INVALID_REQUEST_BODY, "수령 장소와 수령 가능 시간은 필수입니다.");
        }

        if (organizationRepository.updateLostItemPickupSettings(userId, enabled, location, hours, additionalNote) == 0) {
            throw CustomException.of(FORBIDDEN_LOST_ITEM_PICKUP_SETTINGS);
        }
        return new LostItemPickupSettingsResponse(enabled, location, hours, additionalNote);
    }

    private static String stripToNull(String value) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    private Organization getActiveOrganization(Integer userId) {
        return organizationRepository.findByUserIdAndIsDeletedFalse(userId)
            .orElseThrow(() -> CustomException.of(FORBIDDEN_LOST_ITEM_PICKUP_SETTINGS));
    }
}
