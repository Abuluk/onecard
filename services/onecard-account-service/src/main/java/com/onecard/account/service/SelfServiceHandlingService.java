package com.onecard.account.service;

import com.onecard.account.dto.HandleSelfServiceRequestDTO;
import com.onecard.account.dto.IssueAdminCardDTO;
import com.onecard.account.dto.SelfServiceRequestType;
import com.onecard.account.mapper.AccountSelfServiceMapper;
import com.onecard.account.mapper.AccountSelfServiceMapper.HandlingAction;
import com.onecard.account.vo.AdminSelfServiceRequestPageVO;
import com.onecard.account.vo.AdminSelfServiceRequestVO;
import com.onecard.account.vo.SelfServiceHandlingEntryVO;
import com.onecard.common.exception.BizException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SelfServiceHandlingService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private final AccountSelfServiceMapper requests;
    private final AccountAdminService accounts;

    public SelfServiceHandlingService(AccountSelfServiceMapper requests, AccountAdminService accounts) {
        this.requests = requests;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public AdminSelfServiceRequestPageVO list(String status, UUID requestId, int page, int size) {
        return new AdminSelfServiceRequestPageVO(requests.adminList(status, requestId, page, size), page, size,
                requests.adminCount(status, requestId));
    }

    @Transactional(readOnly = true)
    public List<SelfServiceHandlingEntryVO> history(UUID requestId) {
        return requests.history(requestId);
    }

    @Transactional
    public AdminSelfServiceRequestVO handle(UUID requestId, HandleSelfServiceRequestDTO command, String actor) {
        var current = requests.lockRequest(requestId);
        if (current == null) throw new BizException("NOT_FOUND", "Service request was not found");
        var action = new HandlingAction(requestId, command.action().name(), actor, command.note().trim());
        var previous = requests.findAction(command.operationId());
        boolean pickup = command.action() == HandleSelfServiceRequestDTO.Action.ISSUE_PICKUP_CARD;
        if (pickup && (command.issuer() == null || command.issuer().isBlank()
                || command.opaqueToken() == null || command.opaqueToken().isBlank())) {
            throw new BizException("VALIDATION_ERROR", "Issuer and physical card token are required");
        }
        if (!pickup && (command.issuer() != null || command.opaqueToken() != null)) {
            throw new BizException("VALIDATION_ERROR", "Card information is only accepted for a pickup");
        }
        if (previous != null) {
            if (!previous.equals(action)) throw conflict();
            if (pickup) issue(current.accountId(), command, actor);
            return current;
        }
        String next = nextStatus(current, command.action());
        try {
            requests.recordAction(command.operationId(), action);
        } catch (DuplicateKeyException duplicate) {
            throw conflict();
        }
        UUID cardId = pickup ? issue(current.accountId(), command, actor) : null;
        requests.resolve(requestId, next, action.note(), cardId);
        return requests.lockRequest(requestId);
    }

    private UUID issue(UUID accountId, HandleSelfServiceRequestDTO command, String actor) {
        return accounts.issueCard(accountId, new IssueAdminCardDTO(command.operationId().toString(),
                command.issuer(), command.opaqueToken()), actor).cardId();
    }

    private static String nextStatus(AdminSelfServiceRequestVO current, HandleSelfServiceRequestDTO.Action action) {
        var request = current.request();
        String status = request.status();
        return switch (action) {
            case VERIFY_AT_COUNTER -> {
                require("RECEIVED".equals(status));
                yield "PENDING_VERIFICATION";
            }
            case RECORD_VERIFICATION -> {
                require("PENDING_VERIFICATION".equals(status));
                yield "VERIFIED";
            }
            case REJECT -> {
                require("RECEIVED".equals(status) || "PENDING_VERIFICATION".equals(status) || "VERIFIED".equals(status));
                yield "REJECTED";
            }
            case ISSUE_PICKUP_CARD -> {
                require("VERIFIED".equals(status) && request.requestType() == SelfServiceRequestType.CARD_PICKUP);
                if (!LocalDate.now(BUSINESS_ZONE).equals(request.pickupDate())) {
                    throw new BizException("PICKUP_DATE_MISMATCH", "The card can be issued on the reserved business day");
                }
                yield "COMPLETED";
            }
        };
    }

    private static void require(boolean allowed) {
        if (!allowed) throw new BizException("SERVICE_REQUEST_ACTION_NOT_ALLOWED", "Action is not available for this request");
    }

    private static BizException conflict() {
        return new BizException("IDEMPOTENCY_CONFLICT", "Handling operation was already used for another action");
    }
}
