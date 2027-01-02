package in.koreatech.koin.acceptance.migration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class LostItemPickupSettingsMigrationTest {

    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.29")
        .withDatabaseName("lost_item_pickup_migration").withUsername("test").withPassword("test");

    @Test
    void 기존_방문_장소는_보존하고_새_안내_설정은_꺼짐으로_시작한다() throws Exception {
        migrateTo("35");
        try (var connection = DriverManager.getConnection(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
             var statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO organizations (user_id, name, location) VALUES (1, '기존 단체', '기존 방문 장소')
                """);

            migrateTo("38");

            try (var result = statement.executeQuery("""
                SELECT location, lost_item_pickup_enabled, lost_item_pickup_location,
                       lost_item_pickup_hours, lost_item_pickup_additional_note
                FROM organizations WHERE user_id = 1
                """)) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("location")).isEqualTo("기존 방문 장소");
                assertThat(result.getBoolean("lost_item_pickup_enabled")).isFalse();
                assertThat(result.wasNull()).isFalse();
                assertThat(result.getString("lost_item_pickup_location")).isNull();
                assertThat(result.getString("lost_item_pickup_hours")).isNull();
                assertThat(result.getString("lost_item_pickup_additional_note")).isNull();
            }
        }
    }

    private void migrateTo(String target) {
        Flyway.configure().dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
            .locations("classpath:db/migration").target(target).load().migrate();
    }
}
