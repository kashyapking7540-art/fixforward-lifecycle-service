package com.fixforward.lifecycle.api;

import com.fixforward.lifecycle.service.LifecycleService;
import com.fixforward.lifecycle.service.ProductPassportClient;
import com.fixforward.lifecycle.service.QuotationEvidenceClient;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LifecycleControllerAuthenticationTest {

    @Test
    void derivesAssessmentOwnerFromVerifiedTokenAndChecksProductPassport() {
        LifecycleService service = mock(LifecycleService.class);
        ProductPassportClient productClient = mock(ProductPassportClient.class);
        LifecycleController controller = new LifecycleController(service, productClient);

        UUID productId = UUID.randomUUID();
        UUID authenticatedCustomerId = UUID.randomUUID();
        String bearer = "original.signed.customer.token";

        LifecycleRequests.Inputs calculationInputs = new LifecycleRequests.Inputs(
                true, false, false, "qualified inspection provider", "inspection-123", Instant.now(),
                null, null, null,
                new LifecycleRequests.MoneyEvidence(new BigDecimal("12000"), "INR",
                        "replacement supplier quote", "quote-123", Instant.now()),
                null, null, null, null, null, null, null, null, null, null);
        LifecycleRequests.Create request = new LifecycleRequests.Create(
                productId, null, null, new BigDecimal("82"), new BigDecimal("3"), calculationInputs);

        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue(bearer)
                .header("alg", "RS256")
                .subject("customer@example.invalid")
                .claim("userId", authenticatedCustomerId.toString())
                .claim("roles", java.util.List.of("ROLE_CUSTOMER"))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .build();

        var response = controller.create(request, jwt);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        verify(productClient).verifyOwnership(productId, bearer);
        var captor = org.mockito.ArgumentCaptor.forClass(LifecycleRequests.Create.class);
        verify(service).create(captor.capture(), org.mockito.ArgumentMatchers.eq(bearer));
        assertThat(captor.getValue().customerId()).isEqualTo(authenticatedCustomerId);
        assertThat(captor.getValue().customerId()).isNotNull();
        assertThat(captor.getValue().productId()).isEqualTo(productId);
        assertThat(captor.getValue().inputs()).isEqualTo(calculationInputs);
    }

    @Test
    void refusesTokenWithoutCustomerIdentityBeforeCallingProductService() {
        LifecycleService service = mock(LifecycleService.class);
        ProductPassportClient productClient = mock(ProductPassportClient.class);
        LifecycleController controller = new LifecycleController(service, productClient);

        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .build();

        LifecycleRequests.Create request = new LifecycleRequests.Create(
                UUID.randomUUID(), UUID.randomUUID(), null,
                new BigDecimal("80"), new BigDecimal("2"));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> controller.create(request, jwt))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(productClient, service);
    }

    @Test
    void mergesAcceptedQuotationRepairEstimateBeforeCalculation() {
        LifecycleService service = mock(LifecycleService.class);
        ProductPassportClient productClient = mock(ProductPassportClient.class);
        QuotationEvidenceClient quotationClient = mock(QuotationEvidenceClient.class);
        LifecycleController controller =
                new LifecycleController(service, productClient, quotationClient);

        UUID repairRequestId = UUID.randomUUID();
        UUID authenticatedCustomerId = UUID.randomUUID();
        Instant now = Instant.now();
        QuotationEvidenceClient.MoneyEvidence repair =
                new QuotationEvidenceClient.MoneyEvidence(
                        new BigDecimal("12500"), "INR",
                        "Quotation Service accepted quotation",
                        UUID.randomUUID().toString(), now);
        when(quotationClient.acceptedRepairEstimate(repairRequestId, "customer.token"))
                .thenReturn(new QuotationEvidenceClient.LifecycleRequestsCreateEvidence(repair));

        LifecycleRequests.Create request = new LifecycleRequests.Create(
                UUID.randomUUID(), null, repairRequestId,
                new BigDecimal("72"), new BigDecimal("4"), null);
        Jwt jwt = Jwt.withTokenValue("customer.token")
                .header("alg", "RS256")
                .claim("userId", authenticatedCustomerId.toString())
                .claim("roles", java.util.List.of("ROLE_CUSTOMER"))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .build();

        controller.create(request, jwt);

        var captor = org.mockito.ArgumentCaptor.forClass(LifecycleRequests.Create.class);
        verify(service).create(captor.capture(), eq("customer.token"));
        assertThat(captor.getValue().inputs()).isNotNull();
        assertThat(captor.getValue().inputs().repairEstimate().amount())
                .isEqualByComparingTo("12500");
        assertThat(captor.getValue().inputs().repairEstimate().sourceReference())
                .isEqualTo(repair.sourceReference());
    }
}
