package com.nile.web;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class ApiErrors extends ResponseEntityExceptionHandler {
    public record ErrorBody(String message) {}

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ErrorBody> handleApiException(ApiException exception) {
        return ResponseEntity.status(exception.status()).body(new ErrorBody(exception.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorBody> handleUnexpectedFailure() {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorBody("The request could not be completed"));
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String message = switch (status.value()) {
            case 400 -> "Invalid or missing request header, path parameter or JSON field";
            case 404 -> "Resource not found";
            case 405 -> "HTTP method not allowed";
            case 415 -> "Expected application/json";
            default -> "The request could not be completed";
        };
        return super.handleExceptionInternal(exception, new ErrorBody(message), headers, status, request);
    }
}
