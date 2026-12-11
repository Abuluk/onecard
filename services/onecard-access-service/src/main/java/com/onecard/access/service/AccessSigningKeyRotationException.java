package com.onecard.access.service;

import org.springframework.http.HttpStatus;

public class AccessSigningKeyRotationException extends RuntimeException {

    private final String code;
    private final HttpStatus status;

    public AccessSigningKeyRotationException(String code, HttpStatus status, String message) {
        super(message);
        this.code = code;
        this.status = status;
    }

    public String code() {
        return code;
    }

    public HttpStatus status() {
        return status;
    }
}
