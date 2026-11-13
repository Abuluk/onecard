package com.onecard.account;

@FunctionalInterface
public interface AccountEventPublisher {

    void publish(AccountOutboxEvent event) throws Exception;
}
