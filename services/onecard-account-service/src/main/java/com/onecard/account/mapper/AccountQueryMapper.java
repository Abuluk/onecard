package com.onecard.account.mapper;

import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.AccountVO;
import com.onecard.account.api.dto.CardStatus;
import com.onecard.account.api.dto.CardVO;
import com.onecard.account.api.dto.CurrencyCode;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public class AccountQueryMapper {
    private final JdbcTemplate jdbc;

    public AccountQueryMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<AccountVO> findAccount(UUID accountId) {
        return jdbc.query("SELECT account_id, subject_source, subject_ref, status, currency "
                        + "FROM account_record WHERE account_id = ?",
                (rs, rowNum) -> new AccountVO(UUID.fromString(rs.getString("account_id")),
                        rs.getString("subject_source"), rs.getString("subject_ref"),
                        AccountStatus.valueOf(rs.getString("status")), CurrencyCode.valueOf(rs.getString("currency"))),
                accountId.toString()).stream().findFirst();
    }

    public Optional<CardVO> findCard(UUID cardId, boolean lock) {
        return jdbc.query("SELECT c.card_id, c.issuer, c.status, ac.account_id FROM card_record c "
                        + "LEFT JOIN account_card ac ON ac.card_id = c.card_id WHERE c.card_id = ?"
                        + (lock ? " FOR UPDATE" : ""),
                (rs, rowNum) -> {
                    String accountId = rs.getString("account_id");
                    return new CardVO(UUID.fromString(rs.getString("card_id")), rs.getString("issuer"),
                            CardStatus.valueOf(rs.getString("status")),
                            accountId == null ? null : UUID.fromString(accountId));
                }, cardId.toString()).stream().findFirst();
    }

    public List<CardVO> findCards(UUID accountId) {
        return jdbc.query("SELECT c.card_id, c.issuer, c.status, ac.account_id FROM account_card ac "
                        + "JOIN card_record c ON c.card_id = ac.card_id WHERE ac.account_id = ? "
                        + "ORDER BY ac.linked_at DESC, c.card_id ASC",
                (rs, rowNum) -> new CardVO(UUID.fromString(rs.getString("card_id")),
                        rs.getString("issuer"), CardStatus.valueOf(rs.getString("status")),
                        UUID.fromString(rs.getString("account_id"))), accountId.toString());
    }
}
