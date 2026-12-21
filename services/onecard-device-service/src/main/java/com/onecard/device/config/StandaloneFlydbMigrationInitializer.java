package com.onecard.device.config;

import com.flydb.core.Flydb;
import org.springframework.beans.factory.InitializingBean;

public class StandaloneFlydbMigrationInitializer implements InitializingBean {

    private final Flydb flydb;

    public StandaloneFlydbMigrationInitializer(Flydb flydb) {
        this.flydb = flydb;
    }

    @Override
    public void afterPropertiesSet() {
        flydb.migrate();
    }
}
