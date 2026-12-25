package com.onecard.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.onecard.account.dto.CreateSelfServiceRequestDTO;
import com.onecard.account.dto.SelfServiceRequestType;
import com.onecard.account.mapper.AccountSelfServiceMapper;
import com.onecard.account.vo.SelfServiceRequestVO;
import com.onecard.common.exception.BizException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AccountSelfServiceTest {
    private static final UUID ACCOUNT_ID = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");
    private static final UUID OPERATION_ID = UUID.fromString("c10c3818-6425-422a-ad3c-6a4dc6912147");

    @Mock
    private AccountSelfServiceMapper requests;

    @InjectMocks
    private AccountSelfService service;

    @Test
    void createsPickupRequestAndReturnsStoredRequest() {
        CreateSelfServiceRequestDTO request = new CreateSelfServiceRequestDTO(OPERATION_ID,
                SelfServiceRequestType.CARD_PICKUP, "校园卡预约领卡", "东区一卡通服务中心",
                java.time.LocalDate.now().plusDays(1));
        SelfServiceRequestVO expected = new SelfServiceRequestVO(UUID.randomUUID(), request.requestType(),
                request.detail(), "PENDING_VERIFICATION", request.pickupLocation(), request.pickupDate(), Instant.now());
        when(requests.create(ACCOUNT_ID, request)).thenReturn(expected);
        when(requests.matches(ACCOUNT_ID, request)).thenReturn(true);

        assertThat(service.create(ACCOUNT_ID, request)).isEqualTo(expected);
    }

    @Test
    void rejectsPickupRequestWithoutLocationOrDate() {
        CreateSelfServiceRequestDTO request = new CreateSelfServiceRequestDTO(OPERATION_ID,
                SelfServiceRequestType.CARD_PICKUP, "校园卡预约领卡", null, null);

        assertThatThrownBy(() -> service.create(ACCOUNT_ID, request))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("Pickup location and date are required");
        verifyNoInteractions(requests);
    }

    @Test
    void rejectsReusingOperationIdWithDifferentRequest() {
        CreateSelfServiceRequestDTO request = new CreateSelfServiceRequestDTO(OPERATION_ID,
                SelfServiceRequestType.CARD_CORRECTION, "卡片读取失败", null, null);
        when(requests.create(ACCOUNT_ID, request)).thenReturn(new SelfServiceRequestVO(UUID.randomUUID(),
                request.requestType(), request.detail(), "RECEIVED", null, null, Instant.now()));
        when(requests.matches(ACCOUNT_ID, request)).thenReturn(false);

        assertThatThrownBy(() -> service.create(ACCOUNT_ID, request))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("operationId was already used");
    }

    @Test
    void listsRecentRequestsForTheAccount() {
        List<SelfServiceRequestVO> expected = List.of(new SelfServiceRequestVO(UUID.randomUUID(),
                SelfServiceRequestType.SPENDING_LIMIT, "每日限额调整", "RECEIVED", null, null, Instant.now()));
        when(requests.list(ACCOUNT_ID)).thenReturn(expected);

        assertThat(service.list(ACCOUNT_ID)).containsExactlyElementsOf(expected);
        verify(requests).list(ACCOUNT_ID);
    }
}
