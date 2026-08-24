package com.razorpay.agentpay.service;

import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.agentpay.exception.ConcurrentTransactionException;
import com.razorpay.agentpay.exception.PriceConflictException;
import com.razorpay.agentpay.exception.PolicyViolationException;
import com.razorpay.agentpay.model.dto.AgentCheckoutRequest;
import com.razorpay.agentpay.model.dto.AgentCheckoutResponse;
import com.razorpay.agentpay.model.entity.AgentAuditLedger;
import com.razorpay.agentpay.model.enums.TransactionState;
import com.razorpay.agentpay.repository.AgentAuditLedgerRepository;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("AgentCommerceGateService — Checkout Orchestration Tests")
class AgentCommerceGateServiceTest {

    @Mock private RedissonClient redissonClient;
    @Mock private PriceVerificationService priceVerificationService;
    @Mock private AuditLedgerService auditLedgerService;
    @Mock private AgentAuditLedgerRepository ledgerRepository;
    @Mock private RazorpayClient razorpayClient;
    @Mock private RLock rLock;
    @Mock private com.razorpay.OrderClient orderClient;

    private AgentCommerceGateService service;
    private AgentCheckoutRequest validRequest;

    @BeforeEach
    void setUp() {
        // Manually construct service to inject mocks properly
        service = new AgentCommerceGateService(
                redissonClient, priceVerificationService,
                auditLedgerService, ledgerRepository, razorpayClient);

        // Inject @Value fields via reflection
        ReflectionTestUtils.setField(service, "lockWaitTimeSeconds", 3L);
        ReflectionTestUtils.setField(service, "lockLeaseTimeSeconds", 5L);
        ReflectionTestUtils.setField(service, "currency", "INR");

        // Razorpay SDK uses public fields — set the mock OrderClient directly
        razorpayClient.orders = orderClient;

        validRequest = AgentCheckoutRequest.builder()
                .agentId("AGENT_TEST_01")
                .clientOrderId("ORDER_001")
                .productId("PROD_API_DATA")
                .quantity(1)
                .claimedAmountPaise(50000L)
                .merchantId("MERCHANT_RAZORPAY_TEST")
                .build();
    }

    @Test
    @DisplayName("Failure 2: Concurrent duplicate order → 409 CONCURRENT_ORDER_IN_FLIGHT")
    void shouldRejectConcurrentDuplicateOrders() throws InterruptedException {
        // Given: lock cannot be acquired (another thread holds it)
        when(redissonClient.getLock(anyString())).thenReturn(rLock);
        when(rLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(false);

        // When/Then: should throw ConcurrentTransactionException
        assertThatThrownBy(() -> service.processCheckout(validRequest))
                .isInstanceOf(ConcurrentTransactionException.class)
                .hasMessageContaining("CONCURRENT_ORDER_IN_FLIGHT");

        // Verify no Razorpay call was made
        verifyNoInteractions(orderClient);
    }

    @Test
    @DisplayName("Pillar 3: Idempotent request returns cached response")
    void shouldReturnCachedResponseForIdempotentRequest() throws InterruptedException {
        // Given: lock acquired, and order already exists in DB
        when(redissonClient.getLock(anyString())).thenReturn(rLock);
        when(rLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(rLock.isHeldByCurrentThread()).thenReturn(true);

        AgentAuditLedger cachedEntry = AgentAuditLedger.builder()
                .agentId("AGENT_TEST_01")
                .clientOrderId("ORDER_001")
                .amountPaise(50000L)
                .state(TransactionState.ORDER_CREATED)
                .razorpayOrderId("order_CACHED123")
                .currentHash("abc123hash")
                .createdAt(OffsetDateTime.now())
                .build();

        when(ledgerRepository.findTopByAgentIdAndClientOrderIdAndStateOrderByCreatedAtDesc(
                eq("AGENT_TEST_01"), eq("ORDER_001"), eq(TransactionState.ORDER_CREATED)))
                .thenReturn(Optional.of(cachedEntry));

        // When
        AgentCheckoutResponse response = service.processCheckout(validRequest);

        // Then: returns cached response, no Razorpay call
        assertThat(response.getRazorpayOrderId()).isEqualTo("order_CACHED123");
        assertThat(response.getMessage()).contains("idempotent");
        verifyNoInteractions(orderClient);
    }

    @Test
    @DisplayName("Failure 1: Price drift/hallucination → 409 PRICE_CONFLICT")
    void shouldRejectWhenPriceDriftDetected() throws InterruptedException {
        // Given: lock acquired, no existing order
        when(redissonClient.getLock(anyString())).thenReturn(rLock);
        when(rLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(rLock.isHeldByCurrentThread()).thenReturn(true);
        when(ledgerRepository.findTopByAgentIdAndClientOrderIdAndStateOrderByCreatedAtDesc(
                anyString(), anyString(), any())).thenReturn(Optional.empty());

        // Price verification throws conflict
        when(priceVerificationService.verifyPriceAttestation(
                eq("PROD_API_DATA"), eq(1), eq(50000L)))
                .thenThrow(new PriceConflictException(50000L, 45000L));

        // Audit entry for the failure
        when(auditLedgerService.appendEntry(anyString(), anyString(), anyLong(),
                eq(TransactionState.FAILED_PRICE_CONFLICT), isNull(), anyString()))
                .thenReturn(AgentAuditLedger.builder().build());

        // When/Then
        assertThatThrownBy(() -> service.processCheckout(validRequest))
                .isInstanceOf(PriceConflictException.class)
                .hasMessageContaining("PRICE_CONFLICT");

        // Verify failure was logged to ledger
        verify(auditLedgerService).appendEntry(
                eq("AGENT_TEST_01"), eq("ORDER_001"), eq(50000L),
                eq(TransactionState.FAILED_PRICE_CONFLICT), isNull(), anyString());

        // No Razorpay call
        verifyNoInteractions(orderClient);
    }

    @Test
    @DisplayName("Spend policy violation → 409 POLICY_VIOLATION")
    void shouldRejectWhenSpendPolicyViolated() throws InterruptedException {
        // Given: lock acquired, no existing order, price attested
        when(redissonClient.getLock(anyString())).thenReturn(rLock);
        when(rLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(rLock.isHeldByCurrentThread()).thenReturn(true);
        when(ledgerRepository.findTopByAgentIdAndClientOrderIdAndStateOrderByCreatedAtDesc(
                anyString(), anyString(), any())).thenReturn(Optional.empty());
        when(priceVerificationService.verifyPriceAttestation(
                anyString(), anyInt(), anyLong())).thenReturn(50000L);

        // Policy enforcement throws violation
        doThrow(new PolicyViolationException("POL_DEFAULT", "DAILY_CAP_EXCEEDED",
                "Daily spend cap exceeded"))
                .when(priceVerificationService).enforceSpendPolicies(eq(50000L), anyString());

        when(auditLedgerService.appendEntry(anyString(), anyString(), anyLong(),
                eq(TransactionState.FAILED_POLICY_VIOLATION), isNull(), anyString()))
                .thenReturn(AgentAuditLedger.builder().build());

        // When/Then
        assertThatThrownBy(() -> service.processCheckout(validRequest))
                .isInstanceOf(PolicyViolationException.class)
                .hasMessageContaining("Daily spend cap exceeded");

        verifyNoInteractions(orderClient);
    }

    @Test
    @DisplayName("Happy path: Successful checkout with Razorpay order creation")
    void shouldCreateRazorpayOrderOnSuccessfulCheckout() throws Exception {
        // Given: lock acquired, no existing order, price attested, policy passed
        when(redissonClient.getLock(anyString())).thenReturn(rLock);
        when(rLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(rLock.isHeldByCurrentThread()).thenReturn(true);
        when(ledgerRepository.findTopByAgentIdAndClientOrderIdAndStateOrderByCreatedAtDesc(
                anyString(), anyString(), any())).thenReturn(Optional.empty());
        when(priceVerificationService.verifyPriceAttestation(
                anyString(), anyInt(), anyLong())).thenReturn(50000L);
        doNothing().when(priceVerificationService).enforceSpendPolicies(anyLong(), anyString());

        // Audit entries
        AgentAuditLedger orderEntry = AgentAuditLedger.builder()
                .currentHash("finalHash123")
                .build();
        when(auditLedgerService.appendEntry(anyString(), anyString(), anyLong(),
                any(TransactionState.class), any(), anyString()))
                .thenReturn(AgentAuditLedger.builder().build())    // INITIATED
                .thenReturn(AgentAuditLedger.builder().build())    // GATED
                .thenReturn(orderEntry);                            // ORDER_CREATED

        // Razorpay mock — OrderClient is already set via public field in setUp()
        Order mockOrder = mock(Order.class);
        when(mockOrder.get("id")).thenReturn("order_RPY_TEST_001");
        when(orderClient.create(any(JSONObject.class))).thenReturn(mockOrder);

        // When
        AgentCheckoutResponse response = service.processCheckout(validRequest);

        // Then
        assertThat(response.getRazorpayOrderId()).isEqualTo("order_RPY_TEST_001");
        assertThat(response.getVerifiedAmountPaise()).isEqualTo(50000L);
        assertThat(response.getState()).isEqualTo(TransactionState.ORDER_CREATED);
        assertThat(response.getLedgerHash()).isEqualTo("finalHash123");

        // Verify audit trail: INITIATED -> GATED -> ORDER_CREATED
        verify(auditLedgerService, times(3)).appendEntry(
                anyString(), anyString(), anyLong(), any(), any(), anyString());
    }

    @Test
    @DisplayName("Failure 3: Razorpay API failure → GATEWAY_ERROR logged to ledger")
    void shouldLogGatewayErrorOnRazorpayFailure() throws Exception {
        // Given: all pre-flight checks pass, but Razorpay fails
        when(redissonClient.getLock(anyString())).thenReturn(rLock);
        when(rLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(rLock.isHeldByCurrentThread()).thenReturn(true);
        when(ledgerRepository.findTopByAgentIdAndClientOrderIdAndStateOrderByCreatedAtDesc(
                anyString(), anyString(), any())).thenReturn(Optional.empty());
        when(priceVerificationService.verifyPriceAttestation(
                anyString(), anyInt(), anyLong())).thenReturn(50000L);
        doNothing().when(priceVerificationService).enforceSpendPolicies(anyLong(), anyString());

        when(auditLedgerService.appendEntry(anyString(), anyString(), anyLong(),
                any(TransactionState.class), any(), anyString()))
                .thenReturn(AgentAuditLedger.builder().build());

        // Razorpay throws
        when(orderClient.create(any(JSONObject.class)))
                .thenThrow(new RazorpayException("Authentication failed"));

        // When/Then
        assertThatThrownBy(() -> service.processCheckout(validRequest))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Payment gateway error");

        // Verify GATEWAY_ERROR was logged
        verify(auditLedgerService).appendEntry(
                eq("AGENT_TEST_01"), eq("ORDER_001"), eq(50000L),
                eq(TransactionState.GATEWAY_ERROR), isNull(),
                argThat(msg -> msg.contains("Razorpay")));
    }
}
