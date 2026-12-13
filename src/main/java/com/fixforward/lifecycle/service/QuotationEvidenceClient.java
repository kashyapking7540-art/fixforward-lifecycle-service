package com.fixforward.lifecycle.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Component
public class QuotationEvidenceClient {
    private final RestClient restClient;

    public QuotationEvidenceClient(
            RestClient.Builder builder,
            @Value("${fixforward.quotation.base-url:http://localhost:8085}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    public LifecycleRequestsCreateEvidence acceptedRepairEstimate(
            UUID repairRequestId, String bearerToken) {
        if (repairRequestId == null) {
            return LifecycleRequestsCreateEvidence.none();
        }
        try {
            Detail[] quotations = restClient.get()
                    .uri("/api/v1/quotations?repairRequestId={repairRequestId}", repairRequestId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                    .retrieve()
                    .body(Detail[].class);

            if (quotations == null) {
                return LifecycleRequestsCreateEvidence.none();
            }
            Detail accepted = Arrays.stream(quotations)
                    .filter(quotation -> "ACCEPTED".equals(quotation.status()))
                    .findFirst()
                    .orElse(null);
            if (accepted == null) {
                return LifecycleRequestsCreateEvidence.none();
            }
            return new LifecycleRequestsCreateEvidence(new MoneyEvidence(
                    accepted.total(),
                    accepted.currency(),
                    "Quotation Service accepted quotation",
                    accepted.id().toString(),
                    accepted.createdAt()));
        } catch (RestClientResponseException exception) {
            throw new QuotationEvidenceException(
                    exception.getStatusCode().value(),
                    "Quotation Service repair estimate could not be retrieved");
        } catch (org.springframework.web.client.ResourceAccessException exception) {
            throw new QuotationEvidenceException(
                    503, "Quotation Service is unavailable");
        }
    }

    public record MoneyEvidence(
            BigDecimal amount,
            String currency,
            String source,
            String sourceReference,
            Instant observedAt) {}

    public record LifecycleRequestsCreateEvidence(MoneyEvidence repairEstimate) {
        static LifecycleRequestsCreateEvidence none() {
            return new LifecycleRequestsCreateEvidence(null);
        }
    }

    public record Detail(
            UUID id,
            UUID repairRequestId,
            UUID customerId,
            String status,
            String currency,
            BigDecimal total,
            Instant createdAt,
            List<Item> items) {}

    public record Item(
            UUID id,
            String kind,
            String description,
            BigDecimal quantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal) {}

    public static class QuotationEvidenceException extends RuntimeException {
        private final int status;

        public QuotationEvidenceException(int status, String message) {
            super(message);
            this.status = status;
        }

        public int getStatus() {
            return status;
        }
    }
}
