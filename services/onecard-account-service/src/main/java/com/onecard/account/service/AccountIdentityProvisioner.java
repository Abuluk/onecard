package com.onecard.account.service;

import java.util.UUID;

public interface AccountIdentityProvisioner {
    UUID provision(String username, String email, String temporaryPassword, String operationId);

    void activate(UUID userId);
}
