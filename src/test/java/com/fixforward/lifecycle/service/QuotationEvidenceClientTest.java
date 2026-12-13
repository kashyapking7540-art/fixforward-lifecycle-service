package com.fixforward.lifecycle.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class QuotationEvidenceClientTest {
    private MockRestServiceServer server;
    private QuotationEvidenceClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new QuotationEvidenceClient(builder, "http://quotation.test");
    }

    @Test
    void mapsAcceptedQuotationTotalToSourcedRepairEstimate() {
        UUID repairRequestId = UUID.randomUUID();
        UUID quotationId = UUID.randomUUID();
        Instant acceptedAt = Instant.parse("2026-12-10T10:15:30Z");
        String bearer = "customer.token";

        server.expect(requestTo("http://quotation.test/api/v1/quotations?repairRequestId=" + repairRequestId))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + bearer))
                .andRespond(withSuccess("""
                        [{"id":"%s","repairRequestId":"%s","status":"ACCEPTED",
                          "currency":"INR","total":12500.00,"createdAt":"%s","items":[]}]
                        """.formatted(quotationId, repairRequestId, acceptedAt), MediaType.APPLICATION_JSON));

        var evidence = client.acceptedRepairEstimate(repairRequestId, bearer);

        assertThat(evidence.repairEstimate().amount()).isEqualByComparingTo(new BigDecimal("12500.00"));
        assertThat(evidence.repairEstimate().currency()).isEqualTo("INR");
        assertThat(evidence.repairEstimate().source()).isEqualTo("Quotation Service accepted quotation");
        assertThat(evidence.repairEstimate().sourceReference()).isEqualTo(quotationId.toString());
        server.verify();
    }

    @Test
    void returnsNoEvidenceWhenNoQuotationIsAccepted() {
        UUID repairRequestId = UUID.randomUUID();
        server.expect(requestTo("http://quotation.test/api/v1/quotations?repairRequestId=" + repairRequestId))
                .andRespond(withSuccess("""
                        [{"id":"%s","repairRequestId":"%s","status":"SUBMITTED",
                          "currency":"INR","total":12500.00,"createdAt":"2026-12-10T10:15:30Z","items":[]}]
                        """.formatted(UUID.randomUUID(), repairRequestId), MediaType.APPLICATION_JSON));

        var evidence = client.acceptedRepairEstimate(repairRequestId, "customer.token");

        assertThat(evidence.repairEstimate()).isNull();
        server.verify();
    }

    @Test
    void failsClosedWhenQuotationServiceIsUnavailable() {
        UUID repairRequestId = UUID.randomUUID();
        server.expect(requestTo("http://quotation.test/api/v1/quotations?repairRequestId=" + repairRequestId))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.acceptedRepairEstimate(repairRequestId, "customer.token"))
                .isInstanceOf(QuotationEvidenceClient.QuotationEvidenceException.class)
                .satisfies(error -> assertThat(
                        ((QuotationEvidenceClient.QuotationEvidenceException) error).getStatus())
                        .isEqualTo(503));
        server.verify();
    }
}
