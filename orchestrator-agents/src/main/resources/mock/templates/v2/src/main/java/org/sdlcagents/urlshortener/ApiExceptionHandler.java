// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    public static class LinkNotFoundException extends RuntimeException {
        public LinkNotFoundException(String code) {
            super("no link with code " + code);
        }
    }

    public static class AliasConflictException extends RuntimeException {
        public AliasConflictException(String message) {
            super(message);
        }
    }

    public static class InvalidUrlException extends RuntimeException {
        public InvalidUrlException(String message) {
            super(message);
        }
    }

    public static class LinkExpiredException extends RuntimeException {
        public LinkExpiredException(String code) {
            super("link has expired: " + code);
        }
    }

    public static class InvalidTtlException extends RuntimeException {
        public InvalidTtlException(String message) {
            super(message);
        }
    }

    @ExceptionHandler(LinkExpiredException.class)
    public ResponseEntity<Map<String, Object>> expired(LinkExpiredException e) {
        return error(HttpStatus.GONE, "link_expired", e.getMessage());
    }

    @ExceptionHandler(InvalidTtlException.class)
    public ResponseEntity<Map<String, Object>> invalidTtl(InvalidTtlException e) {
        return error(HttpStatus.BAD_REQUEST, "invalid_ttl", e.getMessage());
    }

    @ExceptionHandler(LinkNotFoundException.class)
    public ResponseEntity<Map<String, Object>> notFound(LinkNotFoundException e) {
        return error(HttpStatus.NOT_FOUND, "not_found", e.getMessage());
    }

    @ExceptionHandler(AliasConflictException.class)
    public ResponseEntity<Map<String, Object>> conflict(AliasConflictException e) {
        return error(HttpStatus.CONFLICT, "alias_conflict", e.getMessage());
    }

    @ExceptionHandler(InvalidUrlException.class)
    public ResponseEntity<Map<String, Object>> invalidUrl(InvalidUrlException e) {
        return error(HttpStatus.BAD_REQUEST, "invalid_url", e.getMessage());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<Map<String, Object>> invalidRequest(Exception e) {
        return error(HttpStatus.BAD_REQUEST, "invalid_request", "invalid request body");
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("error", Map.of("code", code, "message", message)));
    }
}
