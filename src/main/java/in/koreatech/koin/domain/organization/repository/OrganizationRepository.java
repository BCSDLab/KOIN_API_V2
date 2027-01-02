package in.koreatech.koin.domain.organization.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import in.koreatech.koin.domain.organization.model.Organization;

public interface OrganizationRepository extends Repository<Organization, Integer> {

    Optional<Organization> findByUserIdAndIsDeletedFalse(Integer userId);

    boolean existsByUserIdAndIsDeletedFalse(Integer userId);

    @Modifying
    @Query(value = """
        UPDATE organizations
        SET lost_item_pickup_enabled = :enabled,
            lost_item_pickup_location = :location,
            lost_item_pickup_hours = :hours,
            lost_item_pickup_additional_note = :additionalNote,
            updated_at = CURRENT_TIMESTAMP
        WHERE user_id = :userId AND is_deleted = false
        """, nativeQuery = true)
    int updateLostItemPickupSettings(
        @Param("userId") Integer userId,
        @Param("enabled") boolean enabled,
        @Param("location") String location,
        @Param("hours") String hours,
        @Param("additionalNote") String additionalNote
    );
}
