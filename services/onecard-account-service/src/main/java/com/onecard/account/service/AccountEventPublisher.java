package com.onecard.account.service;

@FunctionalInterface
public interface AccountEventPublisher {

    void publish(AccountOutboxEvent event) throws Exception;
}
