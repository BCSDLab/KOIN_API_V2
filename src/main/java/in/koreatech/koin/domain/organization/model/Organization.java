package in.koreatech.koin.domain.organization.model;

import org.hibernate.annotations.ColumnDefault;

import in.koreatech.koin.common.model.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "organizations")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Organization extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @NotNull
    @Column(name = "user_id", nullable = false, unique = true)
    private Integer userId;

    @NotNull
    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @NotNull
    @Column(name = "location", nullable = false, length = 255)
    private String location;

    @NotNull
    @Column(name = "is_deleted", nullable = false)
    private Boolean isDeleted = false;

    @ColumnDefault("0")
    @Column(name = "lost_item_pickup_enabled", nullable = false)
    private boolean lostItemPickupEnabled;

    @Column(name = "lost_item_pickup_location", length = 255)
    private String lostItemPickupLocation;

    @Column(name = "lost_item_pickup_hours", length = 255)
    private String lostItemPickupHours;

    @Column(name = "lost_item_pickup_additional_note", length = 1000)
    private String lostItemPickupAdditionalNote;
}
