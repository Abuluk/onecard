package com.onecard.device.exception;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = "com.onecard.device.controller")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DeviceApiExceptionHandler {

    @ExceptionHandler(BizException.class)
    public ResponseEntity<Result<Void>> businessException(BizException exception) {
        HttpStatus status = switch (exception.getCode()) {
            case "NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "IDEMPOTENCY_CONFLICT", "DEVICE_CREDENTIAL_CONFLICT", "DEVICE_STATE_CONFLICT" ->
                    HttpStatus.CONFLICT;
            case "ACCESS_DENIED" -> HttpStatus.FORBIDDEN;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status).body(Result.failure(exception.getCode(), exception.getMessage()));
    }
}
