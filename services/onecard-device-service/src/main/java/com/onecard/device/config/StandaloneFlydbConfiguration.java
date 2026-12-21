package com.onecard.device.config;

import com.flydb.core.Flydb;
import org.springframework.boot.sql.init.dependency.DatabaseInitializationDependencyConfigurer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;

import javax.sql.DataSource;

@Configuration(proxyBeanMethods = false)
@Profile("standalone")
@ConditionalOnProperty(prefix = "flydb", name = "enabled", havingValue = "true")
@Import(DatabaseInitializationDependencyConfigurer.class)
public class StandaloneFlydbConfiguration {

    @Bean
    Flydb standaloneFlydb(DataSource dataSource) {
        return Flydb.configure()
                .dataSource(dataSource)
                .databaseType("opengauss")
                .locations("classpath:db/migration-opengauss")
                .baselineOnMigrate(false)
                .validateOnMigrate(true)
                .outOfOrder(false)
                .cleanDisabled(true)
                .load();
    }

    @Bean
    StandaloneFlydbMigrationInitializer standaloneFlydbMigrationInitializer(Flydb standaloneFlydb) {
        return new StandaloneFlydbMigrationInitializer(standaloneFlydb);
    }
}
