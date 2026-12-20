package com.onecard.account.service;

import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.CreateAccountDTO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.CreateReservationDTO;
import com.onecard.account.api.dto.RegisterCardDTO;
import com.onecard.account.api.dto.BindCardDTO;
import com.onecard.account.api.dto.ReleaseReservationDTO;
import com.onecard.account.api.dto.ReservationVO;
import com.onecard.account.dto.AdminAccountQuery;
import com.onecard.account.dto.AdminCreateAccountDTO;
import com.onecard.account.dto.CreateAdminReservationDTO;
import com.onecard.account.dto.IssueAdminCardDTO;
import com.onecard.account.dto.ReleaseAdminReservationDTO;
import com.onecard.account.dto.ChangeAdminAccountStatusDTO;
import com.onecard.account.mapper.AccountAdminMapper;
import com.onecard.account.vo.AdminAccountPageVO;
import com.onecard.account.vo.AdminAccountSummaryVO;
import com.onecard.account.vo.AdminAccountVO;
import com.onecard.account.vo.AdminAuditPageVO;
import com.onecard.account.vo.AdminCardVO;
import com.onecard.account.vo.AdminIdentityCapabilitiesVO;
import com.onecard.account.vo.AdminReservationVO;
import com.onecard.common.exception.BizException;
import java.util.UUID;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class AccountAdminService {
    private final AccountAdminMapper mapper;
    private final AccountDomainService accounts;
    private final ObjectProvider<AccountIdentityProvisioner> identityProvisioners;

    public AccountAdminService(AccountAdminMapper mapper, AccountDomainService accounts,
            ObjectProvider<AccountIdentityProvisioner> identityProvisioners) {
        this.mapper = mapper;
        this.accounts = accounts;
        this.identityProvisioners = identityProvisioners;
    }

    public AdminAccountPageVO list(AdminAccountQuery query) {
        long offset = (long) query.page() * query.size();
        return new AdminAccountPageVO(mapper.findAccounts(query.search(), query.status(), query.size(), offset),
                query.page(), query.size(), mapper.countAccounts(query.search(), query.status()));
    }

    public AdminAccountSummaryVO summary() {
        return mapper.summary();
    }

    public AdminIdentityCapabilitiesVO identityCapabilities() {
        return new AdminIdentityCapabilitiesVO(identityProvisioners.getIfAvailable() != null);
    }

    public AdminAccountVO get(UUID accountId) {
        return mapper.findAccounts(accountId.toString(), null, 1, 0).stream().findFirst()
                .orElseThrow(() -> new BizException("NOT_FOUND", "Account was not found"));
    }

    public List<AdminCardVO> cards(UUID accountId) {
        get(accountId);
        return mapper.findCards(accountId);
    }

    public AdminCardVO issueCard(UUID accountId, IssueAdminCardDTO request, String actor) {
        String registrationOperationId = request.operationId() + ":register";
        String bindingOperationId = request.operationId() + ":bind";
        var card = accounts.registerCard(new RegisterCardDTO(registrationOperationId, request.issuer(),
                request.opaqueToken()), actor);
        var bound = accounts.bindCard(accountId, card.cardId(), new BindCardDTO(bindingOperationId, actor), actor);
        return new AdminCardVO(bound.cardId(), bound.issuer(), bound.status().name());
    }

    public AdminReservationVO createReservation(UUID accountId, CreateAdminReservationDTO request, String actor) {
        ReservationVO reservation = accounts.createReservation(new CreateReservationDTO(request.operationId(),
                accountId, request.cardId(), request.terminalId(), request.amount(), CurrencyCode.CNY,
                request.tokenVersion(), request.expiresAt()), actor);
        return AdminReservationVO.from(reservation);
    }

    public AdminReservationVO releaseReservation(UUID reservationId, ReleaseAdminReservationDTO request, String actor) {
        ReservationVO current = accounts.getReservation(reservationId);
        ReservationVO released = accounts.releaseReservation(reservationId,
                new ReleaseReservationDTO(request.operationId(), request.amount(), request.reason()), actor);
        get(current.accountId());
        return AdminReservationVO.from(released);
    }

    public AdminAccountVO create(AdminCreateAccountDTO request, String actor) {
        AccountIdentityProvisioner identity = identityProvisioners.getIfAvailable();
        if (identity == null) {
            throw new BizException("IDENTITY_PROVISIONING_UNAVAILABLE",
                    "Keycloak account provisioning is not configured");
        }

        UUID accountId = identity.provision(request.username(), request.email(), request.temporaryPassword(),
                request.operationId());
        accounts.createAccount(accountId, new CreateAccountDTO(request.operationId(), request.subjectSource(),
                request.subjectRef(), CurrencyCode.CNY), actor);
        identity.activate(accountId);
        return get(accountId);
    }

    public AdminAccountVO changeStatus(UUID accountId, ChangeAdminAccountStatusDTO request, String actor) {
        accounts.changeAccountStatus(accountId, new com.onecard.account.api.dto.ChangeAccountStatusDTO(
                request.operationId(), request.targetStatus(), request.reason()), actor);
        return get(accountId);
    }

    public AdminAuditPageVO audit(int page, int size) {
        long offset = (long) page * size;
        return new AdminAuditPageVO(mapper.findAuditRecords(size, offset), page, size,
                mapper.countAuditRecords());
    }
}
