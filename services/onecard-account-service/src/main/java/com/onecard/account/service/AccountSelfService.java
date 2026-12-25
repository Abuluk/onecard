package com.onecard.account.service;

import com.onecard.account.dto.CreateSelfServiceRequestDTO;
import com.onecard.account.dto.SelfServiceRequestType;
import com.onecard.account.mapper.AccountSelfServiceMapper;
import com.onecard.account.vo.SelfServiceRequestVO;
import com.onecard.common.exception.BizException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountSelfService {
    private final AccountSelfServiceMapper requests;

    public AccountSelfService(AccountSelfServiceMapper requests) {
        this.requests = requests;
    }

    @Transactional
    public SelfServiceRequestVO create(UUID accountId, CreateSelfServiceRequestDTO request) {
        if (request.requestType() == SelfServiceRequestType.CARD_PICKUP) {
            if (request.pickupLocation() == null || request.pickupLocation().isBlank() || request.pickupDate() == null) {
                throw new BizException("VALIDATION_ERROR", "Pickup location and date are required");
            }
            if (request.pickupDate().isBefore(LocalDate.now(ZoneId.of("Asia/Shanghai")))) {
                throw new BizException("VALIDATION_ERROR", "Pickup date must not be in the past");
            }
        } else if (request.pickupLocation() != null || request.pickupDate() != null) {
            throw new BizException("VALIDATION_ERROR", "Pickup details are only valid for card pickup requests");
        }
        SelfServiceRequestVO created = requests.create(accountId, request);
        if (!requests.matches(accountId, request)) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "operationId was already used for a different request");
        }
        return created;
    }

    @Transactional(readOnly = true)
    public List<SelfServiceRequestVO> list(UUID accountId) {
        return requests.list(accountId);
    }
}
