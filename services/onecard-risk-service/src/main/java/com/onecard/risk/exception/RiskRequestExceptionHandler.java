package com.onecard.risk.exception;

import com.onecard.common.result.Result;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = "com.onecard.risk.controller")
public class RiskRequestExceptionHandler {
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<Result<Void>> missingHeader(MissingRequestHeaderException exception) {
        return ResponseEntity.badRequest().body(Result.failure("VALIDATION_ERROR", "Request validation failed"));
    }
}
