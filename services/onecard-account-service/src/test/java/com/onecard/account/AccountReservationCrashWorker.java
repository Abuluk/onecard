package com.onecard.account;

import com.onecard.account.service.AccountDomainService;

import com.onecard.account.api.dto.CreateReservationDTO;
import com.onecard.account.api.dto.CurrencyCode;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

public class AccountReservationCrashWorker {

    public static void main(String[] args) {
        try (HikariDataSource dataSource = new HikariDataSource()) {
            dataSource.setJdbcUrl(System.getenv("ONECARD_ACCOUNT_LEDGER_IT_URL"));
            dataSource.setUsername(System.getenv("ONECARD_ACCOUNT_LEDGER_IT_USERNAME"));
            dataSource.setPassword(System.getenv("ONECARD_ACCOUNT_LEDGER_IT_PASSWORD"));
            JdbcTemplate jdbc = new JdbcTemplate(dataSource) {
                @Override
                public int update(String sql, Object... parameters) {
                    int rows = super.update(sql, parameters);
                    if (args.length == 4 && sql.startsWith("INSERT INTO account_outbox")) Runtime.getRuntime().halt(77);
                    return rows;
                }
            };
            var service = new AccountDomainService(jdbc,
                    new com.onecard.account.mapper.AccountReviewHoldMapper(jdbc),
                    new DataSourceTransactionManager(dataSource), JsonMapper.builder().build());
            service.createReservation(new CreateReservationDTO(args[0], UUID.fromString(args[1]),
                    UUID.fromString(args[2]), "terminal-crash", "7.00", CurrencyCode.CNY, 1L,
                    Instant.parse(args[3])), "transaction");
            if (args.length == 5 && "after-commit".equals(args[4])) Runtime.getRuntime().halt(78);
            throw new IllegalStateException("Reservation completed without reaching the crash point");
        }
    }
}
