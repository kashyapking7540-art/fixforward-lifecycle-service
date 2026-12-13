package com.fixforward.lifecycle.api;

import com.fixforward.lifecycle.service.ProductPassportClient;
import com.fixforward.lifecycle.service.LifecycleExplanationClient;
import com.fixforward.lifecycle.service.QuotationEvidenceClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

import java.util.Map;
import java.util.NoSuchElementException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<Map<String, String>> notFound(Exception ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalidRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", "Invalid lifecycle assessment request"));
    }

    @ExceptionHandler(ProductPassportClient.ProductPassportException.class)
    ResponseEntity<Map<String, String>> productFailure(ProductPassportClient.ProductPassportException ex) {
        if (ex.getStatus() == 401 || ex.getStatus() == 403) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Product ownership could not be verified"));
        }
        if (ex.getStatus() == 404) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "Product passport not found"));
        }
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("error", "Product Service is unavailable"));
    }

    @ExceptionHandler(LifecycleExplanationClient.LifecycleExplanationException.class)
    ResponseEntity<Map<String, String>> lifecycleAiFailure(LifecycleExplanationClient.LifecycleExplanationException ex) {
        HttpStatus status = ex.getStatus() == 503 ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY;
        return ResponseEntity.status(status)
                .body(Map.of("error", "AI explanation is currently unavailable"));
    }

    @ExceptionHandler(QuotationEvidenceClient.QuotationEvidenceException.class)
    ResponseEntity<Map<String, String>> quotationFailure(
            QuotationEvidenceClient.QuotationEvidenceException ex) {
        if (ex.getStatus() == 401 || ex.getStatus() == 403) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Repair request quotation access could not be verified"));
        }
        if (ex.getStatus() == 404) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "Repair request or accepted quotation not found"));
        }
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("error", "Quotation Service is unavailable"));
    }

    @ExceptionHandler(ResourceAccessException.class)
    ResponseEntity<Map<String, String>> productTransportFailure(ResourceAccessException ex) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("error", "Product Service is unavailable"));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, String>> internalFailure(Exception ex) {
        // Do not misreport persistence/programming failures as client errors or leak internals.
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error", "An internal lifecycle service error occurred"));
    }
}
