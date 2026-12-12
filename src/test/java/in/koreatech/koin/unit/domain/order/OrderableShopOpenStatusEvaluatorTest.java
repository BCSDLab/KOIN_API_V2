package in.koreatech.koin.unit.domain.order;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.mockito.BDDMockito.given;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import in.koreatech.koin.domain.order.shop.dto.shoplist.OrderableShopOpenInfo;
import in.koreatech.koin.domain.order.shop.model.domain.OrderableShopOpenStatus;
import in.koreatech.koin.domain.order.shop.model.readmodel.OrderableShopBaseInfo;
import in.koreatech.koin.domain.order.shop.repository.OrderableShopListQueryRepository;
import in.koreatech.koin.unit.fixture.OrderableShopOpenInfoFixture;
import in.koreatech.koin.domain.order.shop.service.OrderableShopOpenStatusEvaluator;

@ExtendWith(MockitoExtension.class)
public class OrderableShopOpenStatusEvaluatorTest {

    @Mock
    private OrderableShopListQueryRepository orderableShopListQueryRepository;

    @InjectMocks
    private OrderableShopOpenStatusEvaluator orderableShopOpenStatusEvaluator;

    private OrderableShopOpenInfo 수요일;

    @BeforeEach
    void setUp() {
        수요일 = OrderableShopOpenInfoFixture.영업_정보(1, "WEDNESDAY", false, LocalTime.of(8, 30), LocalTime.of(22, 0));
    }

    @Test
    @DisplayName("사장님이 영업 중 상태로 설정한 상점은 요일별 영업 정보와 현재 요일, 시간과 관련 없이 항상 OPERATING 상태여야 한다")
    void determineOpenStatus_ShopOpenAlwaysOperating() {
        // Given
        Boolean shopIsOpen = true; // 영업 중 상태 = shopIsOpen 이 true

        // When
        OrderableShopOpenStatus orderableShopOpenStatus = orderableShopOpenStatusEvaluator.determineOpenStatus(수요일,
            DayOfWeek.TUESDAY, LocalTime.now(), shopIsOpen);

        //Then
        assertThat(orderableShopOpenStatus).isEqualTo(OrderableShopOpenStatus.OPERATING);
    }

    @Test
    @DisplayName("가게의 영업 시간이지만, 사장님이 영업 중 상태로 설정 하지 않는 가게는 PREPARING 상태여야 한다")
    void determineOpenStatus_ShopWithinHoursNotOpenPreparing() {
        // Given
        Boolean shopIsOpen = false;
        LocalTime now = LocalTime.of(12, 0);

        // When
        OrderableShopOpenStatus orderableShopOpenStatus = orderableShopOpenStatusEvaluator.determineOpenStatus(수요일,
            DayOfWeek.WEDNESDAY, now, shopIsOpen);

        //Then
        assertThat(orderableShopOpenStatus).isEqualTo(OrderableShopOpenStatus.PREPARING);
    }

    @Test
    @DisplayName("가게의 영업 시간이 아니고, 사장님이 영업 중 상태로 설정 하지 않는 가게는 CLOSED 상태여야 한다")
    void determineOpenStatus_ShopOutsideHoursNotOpenClosed() {
        // Given
        Boolean shopIsOpen = false;
        LocalTime now = LocalTime.of(23, 0);

        // When
        OrderableShopOpenStatus orderableShopOpenStatus = orderableShopOpenStatusEvaluator.determineOpenStatus(수요일,
            DayOfWeek.WEDNESDAY, now, shopIsOpen);

        //Then
        assertThat(orderableShopOpenStatus).isEqualTo(OrderableShopOpenStatus.CLOSED);
    }

    @Test
    @DisplayName("오늘 요일의 영업 정보가 없고, 사장님이 영업 중 상태로 설정 하지 않는 가게는 CLOSED 상태여야 한다")
    void determineOpenStatus_NoScheduleTodayNotOpenClosed() {
        // Given
        Boolean shopIsOpen = false;

        // When
        OrderableShopOpenStatus orderableShopOpenStatus = orderableShopOpenStatusEvaluator.determineOpenStatus(null,
            DayOfWeek.WEDNESDAY, LocalTime.of(12, 0), shopIsOpen);

        //Then
        assertThat(orderableShopOpenStatus).isEqualTo(OrderableShopOpenStatus.CLOSED);
    }

    @Test
    @DisplayName("영업 정보가 없는 가게가 섞여 있어도 각 가게의 영업 상태를 계산한다")
    void findOpenStatusByShopBasicInfos_ShopWithoutScheduleClosed() {
        // Given
        OrderableShopBaseInfo 영업정보_없는_가게 = 상점_기본_정보(1, false);
        OrderableShopBaseInfo 영업중인_가게 = 상점_기본_정보(2, true);
        given(orderableShopListQueryRepository.findAllShopOpensByShopIds(List.of(1, 2)))
            .willReturn(Map.of());

        // When
        Map<Integer, OrderableShopOpenStatus> openStatusMap =
            orderableShopOpenStatusEvaluator.findOpenStatusByShopBasicInfos(List.of(영업정보_없는_가게, 영업중인_가게));

        //Then
        assertThat(openStatusMap.get(1)).isEqualTo(OrderableShopOpenStatus.CLOSED);
        assertThat(openStatusMap.get(2)).isEqualTo(OrderableShopOpenStatus.OPERATING);
    }

    private OrderableShopBaseInfo 상점_기본_정보(Integer shopId, Boolean isOpen) {
        return new OrderableShopBaseInfo(shopId, shopId, "가게" + shopId, true, true, false, 10000, 0.0, 0L, 0, 0,
            isOpen);
    }
}
