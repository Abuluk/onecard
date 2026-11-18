package com.onecard.account.service;

import com.onecard.account.entity.AccountOutboxEvent;

@FunctionalInterface
public interface AccountEventPublisher {

    void publish(AccountOutboxEvent event) throws Exception;
}
