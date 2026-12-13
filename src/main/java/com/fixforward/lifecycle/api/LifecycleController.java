package com.fixforward.lifecycle.api;

import com.fixforward.lifecycle.service.LifecycleService;
import com.fixforward.lifecycle.service.ProductPassportClient;
import com.fixforward.lifecycle.service.QuotationEvidenceClient;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/lifecycle-assessments")
public class LifecycleController {
    private final LifecycleService service;
    private final ProductPassportClient productPassportClient;
    private final QuotationEvidenceClient quotationEvidenceClient;

    public LifecycleController(LifecycleService service, ProductPassportClient productPassportClient) {
        this(service, productPassportClient, null);
    }

    @Autowired
    public LifecycleController(LifecycleService service,
                               ProductPassportClient productPassportClient,
                               QuotationEvidenceClient quotationEvidenceClient) {
        this.service = service;
        this.productPassportClient = productPassportClient;
        this.quotationEvidenceClient = quotationEvidenceClient;
    }

    @PostMapping
    public ResponseEntity<LifecycleResponses> create(
            @Valid @RequestBody LifecycleRequests.Create request,
            @AuthenticationPrincipal Jwt jwt) {
        String userId = jwt.getClaimAsString("userId");
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("Authenticated token is missing userId");
        }
        UUID authenticatedCustomerId;
        try {
            authenticatedCustomerId = UUID.fromString(userId);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Authenticated token contains invalid userId");
        }

        // Never trust customerId supplied in the request body.
        productPassportClient.verifyOwnership(request.productId(), jwt.getTokenValue());
        LifecycleRequests.Create trustedRequest = mergeAcceptedQuotationEvidence(
                request, authenticatedCustomerId, jwt.getTokenValue());
        return ResponseEntity.status(201).body(service.create(trustedRequest, jwt.getTokenValue()));
    }

    private LifecycleRequests.Create mergeAcceptedQuotationEvidence(
            LifecycleRequests.Create request,
            UUID authenticatedCustomerId,
            String bearerToken) {
        LifecycleRequests.Inputs inputs = request.inputs();
        if (quotationEvidenceClient == null || request.repairRequestId() == null) {
            return new LifecycleRequests.Create(
                    request.productId(), authenticatedCustomerId, request.repairRequestId(),
                    request.conditionScore(), request.ageYears(), inputs);
        }
        var evidence = quotationEvidenceClient.acceptedRepairEstimate(
                request.repairRequestId(), bearerToken);
        if (evidence == null || evidence.repairEstimate() == null
                || (inputs != null && inputs.repairEstimate() != null)) {
            return new LifecycleRequests.Create(
                    request.productId(), authenticatedCustomerId, request.repairRequestId(),
                    request.conditionScore(), request.ageYears(), inputs);
        }
        var quotation = evidence.repairEstimate();
        LifecycleRequests.MoneyEvidence repairEstimate =
                new LifecycleRequests.MoneyEvidence(
                        quotation.amount(), quotation.currency(), quotation.source(),
                        quotation.sourceReference(), quotation.observedAt());
        if (inputs == null) {
            inputs = new LifecycleRequests.Inputs(
                    null, null, null, null, null, null, null, null, null,
                    repairEstimate, null, null, null, null, null, null,
                    null, null, null, null);
        } else {
            inputs = new LifecycleRequests.Inputs(
                    inputs.safeToContinue(), inputs.criticalSafetyIssue(), inputs.donationAccepted(),
                    inputs.inspectionSource(), inputs.inspectionReference(), inputs.inspectionObservedAt(),
                    inputs.donationAcceptanceSource(), inputs.donationAcceptanceReference(),
                    inputs.donationAcceptanceObservedAt(),
                    repairEstimate, inputs.replacementPrice(), inputs.sellOffer(), inputs.sellFees(),
                    inputs.tradeInCredit(), inputs.refurbishmentCost(), inputs.expectedResaleValue(),
                    inputs.recyclingProceeds(), inputs.recyclingCost(),
                    inputs.partsRecoveryValue(), inputs.partsRecoveryCost());
        }
        LifecycleRequests.Create trustedRequest = new LifecycleRequests.Create(
                request.productId(), authenticatedCustomerId, request.repairRequestId(),
                request.conditionScore(), request.ageYears(), inputs);
        return trustedRequest;
    }

    @GetMapping("/{id}")
    public LifecycleResponses get(@PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        // Ownership is enforced by the service query below; no body identity is accepted.
        String userId = jwt.getClaimAsString("userId");
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("Authenticated token is missing userId");
        }
        return service.getForCustomer(id, UUID.fromString(userId));
    }
}
