package com.onecard.access.service;

public class PersonnelAccessConflictException extends RuntimeException {

    private final String code;

    public PersonnelAccessConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
