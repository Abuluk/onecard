package com.onecard.access.exception;

import com.onecard.access.service.DoorPolicyService;
import com.onecard.access.service.AccessSnapshotDeliveryService;
import com.onecard.access.service.AccessAuditArchiveException;
import com.onecard.access.service.AccessSigningKeyRotationException;
import com.onecard.access.service.PersonnelAccessConflictException;
import com.onecard.common.result.Result;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AccessApiExceptionHandler {

    @ExceptionHandler(DoorPolicyService.DoorPolicyPublicationException.class)
    public ResponseEntity<Result<Void>> publicationRejected(
            DoorPolicyService.DoorPolicyPublicationException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Result.failure("DOOR_POLICY_REJECTED",
                "Door policy publication failed validation for " + exception.doorId() + ": "
                        + exception.violations()));
    }

    @ExceptionHandler(DoorPolicyService.IdempotencyConflictException.class)
    public ResponseEntity<Result<Void>> idempotencyConflict(
            DoorPolicyService.IdempotencyConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Result.failure("IDEMPOTENCY_CONFLICT", exception.getMessage()));
    }

    @ExceptionHandler(AccessSnapshotDeliveryService.IdempotencyConflictException.class)
    public ResponseEntity<Result<Void>> snapshotDeliveryIdempotencyConflict(
            AccessSnapshotDeliveryService.IdempotencyConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Result.failure("IDEMPOTENCY_CONFLICT", exception.getMessage()));
    }

    @ExceptionHandler(PersonnelAccessConflictException.class)
    public ResponseEntity<Result<Void>> personnelConflict(PersonnelAccessConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Result.failure(exception.code(), exception.getMessage()));
    }

    @ExceptionHandler(AccessAuditArchiveException.class)
    public ResponseEntity<Result<Void>> auditArchiveConflict(AccessAuditArchiveException exception) {
        return ResponseEntity.status(exception.status()).body(Result.failure(exception.code(), exception.getMessage()));
    }

    @ExceptionHandler(AccessSigningKeyRotationException.class)
    public ResponseEntity<Result<Void>> signingKeyRotationError(AccessSigningKeyRotationException exception) {
        return ResponseEntity.status(exception.status())
                .body(Result.failure(exception.code(), exception.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Result<Void>> invalidRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Result.failure("VALIDATION_ERROR", exception.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Result<Void>> stateConflict(IllegalStateException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Result.failure("DOOR_POLICY_STATE_CONFLICT", exception.getMessage()));
    }

    @ExceptionHandler({MissingRequestHeaderException.class, HandlerMethodValidationException.class})
    public ResponseEntity<Result<Void>> missingOrInvalidRequestField(Exception exception) {
        return ResponseEntity.badRequest().body(Result.failure("VALIDATION_ERROR", "Request validation failed"));
    }

}
