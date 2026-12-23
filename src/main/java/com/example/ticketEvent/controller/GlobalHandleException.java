package com.example.ticketEvent.controller;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.example.ticketEvent.domain.dto.ErrorDTO;
import com.example.ticketEvent.exceptions.EventNotFoundException;
import com.example.ticketEvent.exceptions.InvalidQrCodeException;
import com.example.ticketEvent.exceptions.OrderExpiredException;
import com.example.ticketEvent.exceptions.OrderNotFoundException;
import com.example.ticketEvent.exceptions.OrderStateConflictException;
import com.example.ticketEvent.exceptions.PaymentFailedException;
import com.example.ticketEvent.exceptions.QrCodeGenerateException;
import com.example.ticketEvent.exceptions.QrCodeNotFoundException;
import com.example.ticketEvent.exceptions.TicketCancellationNotAllowedException;
import com.example.ticketEvent.exceptions.TicketLimitExceededException;
import com.example.ticketEvent.exceptions.TicketNotFoundException;
import com.example.ticketEvent.exceptions.TicketPurchaseNotAllowedException;
import com.example.ticketEvent.exceptions.TicketSoldOutException;
import com.example.ticketEvent.exceptions.TicketTypeNotFoundException;
import com.example.ticketEvent.exceptions.UpdateEventException;
import com.example.ticketEvent.exceptions.UserNotFoundException;

import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.PessimisticLockException;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;

@RestControllerAdvice
@Slf4j
public class GlobalHandleException {

    @ExceptionHandler(TicketNotFoundException.class)
    public ResponseEntity<ErrorDTO> handleTicketNotFoundException(TicketNotFoundException ex) {
        log.warn("Ticket not found: {}", ex.getMessage());
        return buildError(HttpStatus.NOT_FOUND, "Ticket not found.");
    }

    @ExceptionHandler(QrCodeNotFoundException.class)
    public ResponseEntity<ErrorDTO> handleQrCodeNotFoundException(QrCodeNotFoundException ex) {
        log.warn("QR code not found: {}", ex.getMessage());
        return buildError(HttpStatus.NOT_FOUND, "QR code not found.");
    }

    @ExceptionHandler(TicketTypeNotFoundException.class)
    public ResponseEntity<ErrorDTO> handleTicketTypeNotFoundException(TicketTypeNotFoundException ex) {
        log.warn("Ticket type not found: {}", ex.getMessage());
        return buildError(HttpStatus.NOT_FOUND, "Ticket type not found.");
    }

    @ExceptionHandler(EventNotFoundException.class)
    public ResponseEntity<ErrorDTO> handleEventNotFoundException(EventNotFoundException ex) {
        log.warn("Event not found: {}", ex.getMessage());
        return buildError(HttpStatus.NOT_FOUND, "Event not found.");
    }

    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ErrorDTO> handleUserException(UserNotFoundException ex) {
        log.warn("User not found: {}", ex.getMessage());
        return buildError(HttpStatus.NOT_FOUND, "User not found.");
    }

    @ExceptionHandler(OrderNotFoundException.class)
    public ResponseEntity<ErrorDTO> handleOrderNotFoundException(OrderNotFoundException ex) {
        log.warn("Order not found: {}", ex.getMessage());
        return buildError(HttpStatus.NOT_FOUND, "Order not found.");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorDTO> handleNoResourceFoundException(NoResourceFoundException ex) {
        log.warn("Resource not found: {}", ex.getResourcePath());
        return buildError(HttpStatus.NOT_FOUND, "Resource not found.");
    }

    @ExceptionHandler(TicketSoldOutException.class)
    public ResponseEntity<ErrorDTO> handleTicketSoldOutException(TicketSoldOutException ex) {
        log.warn("Ticket sold out: {}", ex.getMessage());
        String message = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : "Ticket is sold out.";
        return buildError(HttpStatus.CONFLICT, message);
    }

    @ExceptionHandler(TicketLimitExceededException.class)
    public ResponseEntity<ErrorDTO> handleTicketLimitExceededException(TicketLimitExceededException ex) {
        log.warn("Ticket limit exceeded: {}", ex.getMessage());
        return buildError(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(TicketPurchaseNotAllowedException.class)
    public ResponseEntity<ErrorDTO> handleTicketPurchaseNotAllowedException(TicketPurchaseNotAllowedException ex) {
        log.warn("Ticket purchase not allowed: {}", ex.getMessage());
        return buildError(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(UpdateEventException.class)
    public ResponseEntity<ErrorDTO> handleUpdateEventException(UpdateEventException ex) {
        log.warn("Event state conflict: {}", ex.getMessage());
        return buildError(HttpStatus.CONFLICT, "Cannot modify event: " + ex.getMessage());
    }

    @ExceptionHandler(OrderExpiredException.class)
    public ResponseEntity<ErrorDTO> handleOrderExpiredException(OrderExpiredException ex) {
        log.warn("Order hold expired: {}", ex.getMessage());
        String message = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : "Order hold has expired.";
        return buildError(HttpStatus.CONFLICT, message);
    }

    @ExceptionHandler(OrderStateConflictException.class)
    public ResponseEntity<ErrorDTO> handleOrderStateConflictException(OrderStateConflictException ex) {
        log.warn("Order state conflict: {}", ex.getMessage());
        return buildError(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(TicketCancellationNotAllowedException.class)
    public ResponseEntity<ErrorDTO> handleTicketCancellationNotAllowedException(
            TicketCancellationNotAllowedException ex) {
        log.warn("Ticket cancellation not allowed: {}", ex.getMessage());
        return buildError(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(PaymentFailedException.class)
    public ResponseEntity<ErrorDTO> handlePaymentFailedException(PaymentFailedException ex) {
        log.warn("Payment failed: {}", ex.getMessage());
        String message = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : "Payment could not be completed. Please try again while your hold is still active.";
        return buildError(HttpStatus.PAYMENT_REQUIRED, message);
    }

    @ExceptionHandler(InvalidQrCodeException.class)
    public ResponseEntity<ErrorDTO> handleInvalidQrCodeException(InvalidQrCodeException ex) {
        log.warn("Invalid QR code payload: {}", ex.getMessage());
        String message = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : "Invalid QR code payload.";
        return buildError(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler({
            PessimisticLockingFailureException.class,
            LockTimeoutException.class,
            PessimisticLockException.class
    })
    public ResponseEntity<ErrorDTO> handleLockingFailure(Exception ex) {
        log.warn("Concurrent lock contention: {}", ex.getMessage());
        return buildError(HttpStatus.CONFLICT, "High booking contention right now. Please try again.");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorDTO> handleIllegalArgumentException(IllegalArgumentException ex) {
        log.warn("Invalid request argument: {}", ex.getMessage());
        return buildError(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorDTO> handleMethodArgumentTypeMismatch(MethodArgumentTypeMismatchException ex) {
        log.warn("Argument type mismatch for '{}': {}", ex.getName(), ex.getMessage());
        return buildError(HttpStatus.BAD_REQUEST, "Invalid parameter format for '" + ex.getName() + "'.");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorDTO> handleHttpMessageNotReadable(HttpMessageNotReadableException ex) {
        log.warn("Malformed request body: {}", ex.getMessage());
        return buildError(HttpStatus.BAD_REQUEST, "Malformed JSON request or invalid field value.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorDTO> handleMethodArgumentNotValid(MethodArgumentNotValidException ex) {
        log.warn("Validation failed: {}", ex.getMessage());
        BindingResult bindingResult = ex.getBindingResult();
        List<FieldError> fieldErrors = bindingResult.getFieldErrors();
        String message = fieldErrors.stream()
                .map(fieldError -> fieldError.getField() + ": " + fieldError.getDefaultMessage())
                .collect(Collectors.joining("; "));
        if (message.isBlank()) {
            message = "Validation error occurred.";
        }
        return buildError(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorDTO> handleConstraintViolationException(ConstraintViolationException ex) {
        log.warn("Constraint violation: {}", ex.getMessage());
        String message = ex.getConstraintViolations().stream()
                .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                .collect(Collectors.joining("; "));
        if (message.isBlank()) {
            message = "Constraint violation occurred.";
        }
        return buildError(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorDTO> handleAccessDeniedException(AccessDeniedException ex) {
        log.warn("Access denied: {}", ex.getMessage());
        String message = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : "You do not have permission to access this resource.";
        return buildError(HttpStatus.FORBIDDEN, message);
    }

    @ExceptionHandler(QrCodeGenerateException.class)
    public ResponseEntity<ErrorDTO> handleQrCodeGenerateException(QrCodeGenerateException ex) {
        log.error("QR code generation failed", ex);
        return buildError(HttpStatus.INTERNAL_SERVER_ERROR, "QR code generation failed.");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorDTO> handleException(Exception ex) {
        log.error("Unhandled exception", ex);
        return buildError(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.");
    }

    private ResponseEntity<ErrorDTO> buildError(HttpStatus status, String message) {
        return new ResponseEntity<>(new ErrorDTO(message), status);
    }
}

