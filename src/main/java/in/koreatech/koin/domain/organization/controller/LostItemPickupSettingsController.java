package in.koreatech.koin.domain.organization.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import in.koreatech.koin.domain.organization.dto.LostItemPickupSettingsRequest;
import in.koreatech.koin.domain.organization.dto.LostItemPickupSettingsResponse;
import in.koreatech.koin.domain.organization.service.LostItemPickupSettingsService;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class LostItemPickupSettingsController implements LostItemPickupSettingsApi {

    private final LostItemPickupSettingsService service;

    @Override
    public ResponseEntity<LostItemPickupSettingsResponse> getSettings(Integer userId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.getSettings(userId));
    }

    @Override
    public ResponseEntity<LostItemPickupSettingsResponse> updateSettings(Integer userId, LostItemPickupSettingsRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.updateSettings(userId, request));
    }
}
