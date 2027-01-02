ALTER TABLE `organizations`
    ADD COLUMN `lost_item_pickup_enabled` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '분실물 수령 안내 표시 여부',
    ADD COLUMN `lost_item_pickup_location` VARCHAR(255) NULL COMMENT '분실물 수령 장소',
    ADD COLUMN `lost_item_pickup_hours` VARCHAR(255) NULL COMMENT '분실물 수령 가능 시간',
    ADD COLUMN `lost_item_pickup_additional_note` VARCHAR(1000) NULL COMMENT '분실물 수령 추가 안내';
