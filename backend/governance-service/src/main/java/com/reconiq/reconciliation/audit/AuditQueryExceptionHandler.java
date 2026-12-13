package com.reconiq.reconciliation.audit;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = AdminAuditController.class)
public class AuditQueryExceptionHandler {

    @ExceptionHandler(AuditQueryException.class)
    ResponseEntity<Map<String, String>> badQuery(AuditQueryException exception) {
        return error(exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<Map<String, String>> wrongType(MethodArgumentTypeMismatchException exception) {
        return error("Invalid value for parameter: " + exception.getName());
    }

    private static ResponseEntity<Map<String, String>> error(String message) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("error", message);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }
}
