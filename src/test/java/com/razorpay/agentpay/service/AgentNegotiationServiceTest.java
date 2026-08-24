package com.razorpay.agentpay.service;

import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.agentpay.model.dto.NegotiateRequest;
import com.razorpay.agentpay.model.dto.NegotiationResponse;
import com.razorpay.agentpay.model.entity.AgentAuditLedger;
import com.razorpay.agentpay.model.entity.Product;
import com.razorpay.agentpay.model.enums.TransactionState;
import com.razorpay.agentpay.repository.ProductRepository;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("AgentNegotiationService — x402 Dynamic Discount Tests")
class AgentNegotiationServiceTest {

    @Mock private ProductRepository productRepository;
    @Mock private AuditLedgerService auditLedgerService;
    @Mock private PriceVerificationService priceVerificationService;
    @Mock private RazorpayClient razorpayClient;
    @Mock private com.razorpay.OrderClient orderClient;

    private AgentNegotiationService service;
    private Product testProduct;
    private NegotiateRequest validBid;

    @BeforeEach
    void setUp() {
        // Manually construct to handle Razorpay SDK public field pattern
        service = new AgentNegotiationService(
                productRepository, auditLedgerService,
                priceVerificationService, razorpayClient);

        ReflectionTestUtils.setField(service, "currency", "INR");

        // Set the public field directly
        razorpayClient.orders = orderClient;

        testProduct = Product.builder()
                .id("PROD_API_DATA")
                .name("Enterprise Financial Stream API")
                .basePricePaise(50000L)
                .minMarginFloorPaise(35000L)
                .stockQuantity(100)
                .build();

        validBid = NegotiateRequest.builder()
                .agentId("AGENT_BUYER_01")
                .resourceId("PROD_API_DATA")
                .offerAmountPaise(40000L)
                .negotiationId("NEG_001")
                .build();
    }

    @Test
    @DisplayName("x402 negotiation accepted: bid >= floor → creates Razorpay order")
    void shouldAcceptBidAboveFloor() throws RazorpayException {
        // Given
        when(productRepository.findById("PROD_API_DATA")).thenReturn(Optional.of(testProduct));
        doNothing().when(priceVerificationService).enforceSpendPolicies(anyLong(), any());

        AgentAuditLedger mockEntry = AgentAuditLedger.builder()
                .currentHash("negotiation_hash_123")
                .build();
        when(auditLedgerService.appendEntry(anyString(), anyString(), anyLong(),
                any(TransactionState.class), any(), anyString()))
                .thenReturn(mockEntry);

        Order mockOrder = mock(Order.class);
        when(mockOrder.get("id")).thenReturn("order_NEG_ACCEPT_001");
        when(orderClient.create(any(JSONObject.class))).thenReturn(mockOrder);

        // When
        NegotiationResponse response = service.processNegotiation(validBid);

        // Then
        assertThat(response.getOutcome()).isEqualTo(TransactionState.NEGOTIATION_ACCEPTED);
        assertThat(response.getRazorpayOrderId()).isEqualTo("order_NEG_ACCEPT_001");
        assertThat(response.getOfferedPricePaise()).isEqualTo(40000L);
        assertThat(response.getBasePricePaise()).isEqualTo(50000L);
        assertThat(response.getMessage()).contains("accepted");
    }

    @Test
    @DisplayName("x402 negotiation accepted: bid exactly at floor")
    void shouldAcceptBidExactlyAtFloor() throws RazorpayException {
        // Given: bid exactly equals the floor (35000)
        NegotiateRequest floorBid = NegotiateRequest.builder()
                .agentId("AGENT_BUYER_01")
                .resourceId("PROD_API_DATA")
                .offerAmountPaise(35000L)
                .negotiationId("NEG_FLOOR")
                .build();

        when(productRepository.findById("PROD_API_DATA")).thenReturn(Optional.of(testProduct));
        doNothing().when(priceVerificationService).enforceSpendPolicies(anyLong(), any());

        AgentAuditLedger mockEntry = AgentAuditLedger.builder()
                .currentHash("floor_hash")
                .build();
        when(auditLedgerService.appendEntry(anyString(), anyString(), anyLong(),
                any(TransactionState.class), any(), anyString()))
                .thenReturn(mockEntry);

        Order mockOrder = mock(Order.class);
        when(mockOrder.get("id")).thenReturn("order_FLOOR_001");
        when(orderClient.create(any(JSONObject.class))).thenReturn(mockOrder);

        // When
        NegotiationResponse response = service.processNegotiation(floorBid);

        // Then
        assertThat(response.getOutcome()).isEqualTo(TransactionState.NEGOTIATION_ACCEPTED);
        assertThat(response.getRazorpayOrderId()).isEqualTo("order_FLOOR_001");
    }

    @Test
    @DisplayName("x402 negotiation rejected: bid < floor → no Razorpay order")
    void shouldRejectBidBelowFloor() {
        // Given: bid below the floor
        NegotiateRequest lowBid = NegotiateRequest.builder()
                .agentId("AGENT_BUYER_01")
                .resourceId("PROD_API_DATA")
                .offerAmountPaise(20000L)
                .negotiationId("NEG_LOW")
                .build();

        when(productRepository.findById("PROD_API_DATA")).thenReturn(Optional.of(testProduct));

        AgentAuditLedger mockEntry = AgentAuditLedger.builder()
                .currentHash("reject_hash")
                .build();
        when(auditLedgerService.appendEntry(anyString(), anyString(), anyLong(),
                any(TransactionState.class), any(), anyString()))
                .thenReturn(mockEntry);

        // When
        NegotiationResponse response = service.processNegotiation(lowBid);

        // Then
        assertThat(response.getOutcome()).isEqualTo(TransactionState.NEGOTIATION_REJECTED);
        assertThat(response.getRazorpayOrderId()).isNull();
        assertThat(response.getMessage()).contains("rejected");

        // No Razorpay interaction
        verifyNoInteractions(orderClient);
    }

    @Test
    @DisplayName("Resource not found → IllegalArgumentException")
    void shouldThrowWhenResourceNotFound() {
        when(productRepository.findById("NONEXISTENT")).thenReturn(Optional.empty());

        NegotiateRequest bad = NegotiateRequest.builder()
                .agentId("AGENT_01")
                .resourceId("NONEXISTENT")
                .offerAmountPaise(30000L)
                .negotiationId("NEG_BAD")
                .build();

        assertThatThrownBy(() -> service.processNegotiation(bad))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Resource not found");
    }

    @Test
    @DisplayName("Audit trail: negotiation records both INITIATED and outcome")
    void shouldRecordFullNegotiationAuditTrail() throws RazorpayException {
        // Given: accepted bid
        when(productRepository.findById("PROD_API_DATA")).thenReturn(Optional.of(testProduct));
        doNothing().when(priceVerificationService).enforceSpendPolicies(anyLong(), any());

        AgentAuditLedger mockEntry = AgentAuditLedger.builder()
                .currentHash("audit_hash")
                .build();
        when(auditLedgerService.appendEntry(anyString(), anyString(), anyLong(),
                any(TransactionState.class), any(), anyString()))
                .thenReturn(mockEntry);

        Order mockOrder = mock(Order.class);
        when(mockOrder.get("id")).thenReturn("order_AUDIT_001");
        when(orderClient.create(any(JSONObject.class))).thenReturn(mockOrder);

        // When
        service.processNegotiation(validBid);

        // Then: verify NEGOTIATION_INITIATED was logged
        verify(auditLedgerService).appendEntry(
                eq("AGENT_BUYER_01"), eq("NEG_001"), eq(40000L),
                eq(TransactionState.NEGOTIATION_INITIATED), isNull(), anyString());

        // And NEGOTIATION_ACCEPTED was logged
        verify(auditLedgerService).appendEntry(
                eq("AGENT_BUYER_01"), eq("NEG_001"), eq(40000L),
                eq(TransactionState.NEGOTIATION_ACCEPTED), eq("order_AUDIT_001"), anyString());
    }
}
