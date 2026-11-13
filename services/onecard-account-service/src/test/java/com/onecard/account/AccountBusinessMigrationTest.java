package com.onecard.account;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountBusinessMigrationTest {

    @Test
    void createsAccountAndLedgerSchemaWithExpectedIdentityAndAmountConstraints() throws Exception {
        String databaseName = "account_v1_" + UUID.randomUUID().toString().replace("-", "");
        String url = "jdbc:h2:mem:" + databaseName + ";MODE=MySQL;DB_CLOSE_DELAY=-1";
        var dataSource = new SingleConnectionDataSource(url, "sa", "", true);
        try {
            Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);

            jdbc.update("INSERT INTO account_record (account_id, subject_source, subject_ref, currency, status) "
                    + "VALUES (?, ?, ?, 'CNY', 'ACTIVE')", uuid(), "directory", "same-subject");
            jdbc.update("INSERT INTO account_record (account_id, subject_source, subject_ref, currency, status) "
                    + "VALUES (?, ?, ?, 'CNY', 'ACTIVE')", uuid(), "directory", "same-subject");
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM account_record WHERE subject_source = ? AND subject_ref = ?",
                    Integer.class, "directory", "same-subject")).isEqualTo(2);

            jdbc.update("INSERT INTO card_record (card_id, issuer, token_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
                    uuid(), "issuer-a", "a".repeat(64));
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO card_record (card_id, issuer, token_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
                    uuid(), "issuer-a", "a".repeat(64))).isInstanceOf(RuntimeException.class);

            assertThat(jdbc.queryForObject(
                    "SELECT numeric_precision FROM information_schema.columns "
                            + "WHERE table_name = 'ACCOUNT_BALANCE' AND column_name = 'BOOK_BALANCE'",
                    Integer.class)).isEqualTo(19);
            assertThat(jdbc.queryForObject(
                    "SELECT numeric_scale FROM information_schema.columns "
                            + "WHERE table_name = 'ACCOUNT_BALANCE' AND column_name = 'BOOK_BALANCE'",
                    Integer.class)).isEqualTo(2);
        } finally {
            dataSource.destroy();
        }
    }

    private static String uuid() {
        return UUID.randomUUID().toString();
    }
}
