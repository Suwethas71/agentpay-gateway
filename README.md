# AgentPay Gateway

> **Autonomous, Deterministic, Cryptographically Verifiable Payment Orchestration for AI Buyer Agents**
>
> 🏆 Razorpay AI Buildathon — Track 01: AI Growth & Agentic Commerce

---

## System Architecture

```
                            ┌──────────────────────────────────────────────────────────────────┐
                            │                    AgentPay Gateway (Spring Boot 3.3)              │
                            │                                                                    │
 ┌──────────────┐           │  ┌─────────────┐   ┌──────────────────┐   ┌─────────────────┐    │
 │              │  HTTP     │  │   AP2        │   │  x402 Commerce   │   │  Checkout       │    │
 │  Autonomous  │──────────►│  │  Discovery   │   │  Controller      │   │  Controller     │    │
 │  AI Buyer    │  Requests │  │  Controller  │   │  (402 Negotiate) │   │  (POST /checkout│    │
 │  Agent       │           │  └──────┬───────┘   └────────┬─────────┘   └───────┬─────────┘    │
 │              │◄──────────│         │                    │                     │              │
 └──────────────┘  JSON     │         ▼                    ▼                     ▼              │
                            │  ┌────────────────────────────────────────────────────────────┐   │
                            │  │                    SERVICE LAYER                            │   │
                            │  │                                                            │   │
                            │  │  ┌──────────────────┐  ┌───────────────────────────────┐  │   │
                            │  │  │ AgentNegotiation  │  │   AgentCommerceGateService    │  │   │
                            │  │  │ Service           │  │                               │  │   │
                            │  │  │ • Evaluate bids   │  │   1. Acquire Redisson Lock    │  │   │
                            │  │  │ • Floor check     │  │   2. Idempotency Check        │  │   │
                            │  │  │ • Create orders   │  │   3. Price Attestation (DB)   │  │   │
                            │  │  └────────┬─────────┘  │   4. Spend Policy Gate        │  │   │
                            │  │           │            │   5. Razorpay Order Create    │  │   │
                            │  │           │            │   6. Audit Ledger Write       │  │   │
                            │  │           │            └───────────┬───────────────────┘  │   │
                            │  │           │                        │                      │   │
                            │  │  ┌────────▼────────────────────────▼──────────────────┐  │   │
                            │  │  │  PriceVerificationService    AuditLedgerService    │  │   │
                            │  │  │  • DB price lookup           • SHA-256 hash chain  │  │   │
                            │  │  │  • Stock validation          • Genesis block       │  │   │
                            │  │  │  • Policy enforcement        • Chain verification  │  │   │
                            │  │  └───────────┬──────────────────────┬─────────────────┘  │   │
                            │  └──────────────┼──────────────────────┼──────────────────────┘   │
                            │                 │                      │                          │
                            └─────────────────┼──────────────────────┼──────────────────────────┘
                                              │                      │
                  ┌───────────────────────────┼──────────────────────┼───────────────────┐
                  │                           │                      │                   │
                  ▼                           ▼                      ▼                   ▼
        ┌──────────────┐          ┌────────────────┐      ┌──────────────┐    ┌──────────────┐
        │              │          │                │      │              │    │              │
        │  PostgreSQL  │          │    Redis +     │      │   Razorpay   │    │  Razorpay    │
        │  (Flyway)    │          │   Redisson     │      │   Test API   │    │  Webhooks    │
        │              │          │  (Dist. Lock)  │      │              │    │              │
        │  • products  │          │                │      │  orders.     │    │  payment.    │
        │  • policies  │          │  lock:agent:   │      │  create()    │    │  captured    │
        │  • ledger    │          │  order:{id}    │      │              │    │              │
        └──────────────┘          └────────────────┘      └──────────────┘    └──────────────┘
```

---

## The 4 Pillars

| # | Pillar | Endpoint | What It Does |
|---|--------|----------|-------------|
| 1 | **HTTP 402 Negotiator** | `GET /api/v1/agent/x402/resource/{id}` | Returns `402 Payment Required` with pricing + counter-offer schema |
| | | `POST /api/v1/agent/x402/negotiate` | Evaluates counter-bid against margin floor |
| 2 | **Zero-Trust Price Gate** | `POST /api/v1/agent/checkout` | Re-verifies price from DB, rejects LLM hallucinations with `409 PRICE_CONFLICT` |
| 3 | **Distributed Lock** | (Internal) | Redisson `RLock` prevents duplicate orders from parallel tool calls |
| 4 | **Crypto Audit Ledger** | `GET /api/v1/agent/audit/{agentId}/verify` | SHA-256 hash chain verification of all transaction states |

---

## Quick Start

### Prerequisites
- Docker & Docker Compose
- Razorpay Test Mode API keys (from https://dashboard.razorpay.com)

### 1. Configure Environment

```bash
export RAZORPAY_KEY_ID=rzp_test_XXXXXXXXXXXX
export RAZORPAY_KEY_SECRET=XXXXXXXXXXXXXXXXXXXXXXXX
```

### 2. Start Everything

```bash
docker-compose up --build
```

This starts PostgreSQL, Redis, and AgentPay Gateway on port 8080.
Flyway runs automatically to create tables and seed data.

### 3. Verify It's Running

```bash
# AP2 Discovery
curl -s http://localhost:8080/.well-known/agent-commerce.json | jq .
```

---

## Test Scripts (curl)

### Flow 1: HTTP 402 Dynamic Negotiation

```bash
# Step 1: Get resource pricing (returns 402)
curl -s -o /dev/null -w "%{http_code}" \
  http://localhost:8080/api/v1/agent/x402/resource/PROD_API_DATA
# Expected: 402

curl -s http://localhost:8080/api/v1/agent/x402/resource/PROD_API_DATA | jq .

# Step 2: Submit a counter-bid ABOVE floor (should accept)
curl -s -X POST http://localhost:8080/api/v1/agent/x402/negotiate \
  -H "Content-Type: application/json" \
  -d '{
    "agentId": "AGENT_BUYER_01",
    "resourceId": "PROD_API_DATA",
    "offerAmountPaise": 42000,
    "negotiationId": "NEG_001"
  }' | jq .
# Expected: 200 with razorpay_order_id

# Step 3: Submit a counter-bid BELOW floor (should reject)
curl -s -X POST http://localhost:8080/api/v1/agent/x402/negotiate \
  -H "Content-Type: application/json" \
  -d '{
    "agentId": "AGENT_BUYER_01",
    "resourceId": "PROD_API_DATA",
    "offerAmountPaise": 20000,
    "negotiationId": "NEG_002"
  }' | jq .
# Expected: 422 NEGOTIATION_REJECTED
```

### Flow 2: Price Drift Rejection (Hallucination Guard)

```bash
# Agent claims wrong price (50001 instead of 50000) → 409 PRICE_CONFLICT
curl -s -X POST http://localhost:8080/api/v1/agent/checkout \
  -H "Content-Type: application/json" \
  -d '{
    "agentId": "AGENT_HALLUC_01",
    "clientOrderId": "ORDER_DRIFT_001",
    "productId": "PROD_API_DATA",
    "quantity": 1,
    "claimedAmountPaise": 50001
  }' | jq .
# Expected: 409 with error_code: "PRICE_CONFLICT"

# Agent uses correct price → 201 Created
curl -s -X POST http://localhost:8080/api/v1/agent/checkout \
  -H "Content-Type: application/json" \
  -d '{
    "agentId": "AGENT_CORRECT_01",
    "clientOrderId": "ORDER_OK_001",
    "productId": "PROD_API_DATA",
    "quantity": 1,
    "claimedAmountPaise": 50000
  }' | jq .
# Expected: 201 with razorpay_order_id
```

### Flow 3: Concurrent Lock Test (Duplicate Prevention)

```bash
# Fire two identical requests simultaneously
curl -s -X POST http://localhost:8080/api/v1/agent/checkout \
  -H "Content-Type: application/json" \
  -d '{
    "agentId": "AGENT_RACE_01",
    "clientOrderId": "ORDER_RACE_001",
    "productId": "PROD_API_DATA",
    "quantity": 1,
    "claimedAmountPaise": 50000
  }' &

curl -s -X POST http://localhost:8080/api/v1/agent/checkout \
  -H "Content-Type: application/json" \
  -d '{
    "agentId": "AGENT_RACE_01",
    "clientOrderId": "ORDER_RACE_001",
    "productId": "PROD_API_DATA",
    "quantity": 1,
    "claimedAmountPaise": 50000
  }' &

wait
# Expected: One returns 201, the other returns 409 CONCURRENT_ORDER_IN_FLIGHT
# OR: Both return 201 with the same idempotent response (second is cached)
```

### Flow 4: Ledger Verification

```bash
# View audit trail
curl -s http://localhost:8080/api/v1/agent/audit/AGENT_CORRECT_01 | jq .

# Verify cryptographic hash chain integrity
curl -s http://localhost:8080/api/v1/agent/audit/AGENT_CORRECT_01/verify | jq .
# Expected: { "chain_intact": true, "message": "All N entries verified..." }
```

---

## Buildathon Bar & Failure Story

### 🏗️ Design Philosophy: "Trust Nothing the LLM Says About Money"

The core insight driving AgentPay is that **LLMs are fundamentally non-deterministic** — they can hallucinate prices, quantities, and even product IDs. A production-grade agentic commerce system must treat every agent payload as adversarial input and verify it against a deterministic source of truth.

### 💥 Failure 1: Agent Context Drift (Price Hallucination)

**What happened:** During testing, we observed that after multiple negotiation rounds, the buyer agent's context window began drifting — it cached a previously negotiated price and submitted it as the "current" price for a standard checkout. This would have resulted in the merchant being underpaid.

**How we caught it:** The `PriceVerificationService` re-queries PostgreSQL for every single checkout request. The LLM-claimed amount (`50001 paise`) was compared against the DB truth (`50000 paise`), and the request was immediately rejected with `409 PRICE_CONFLICT` **before any Razorpay API call was made**.

**Design decision:** We chose to make this check happen synchronously inside the Redisson lock, ensuring that even if the agent's price is stale by milliseconds, it cannot create an order at the wrong price.

### 💥 Failure 2: Parallel Tool Execution Race Condition

**What happened:** Modern AI agents (GPT-4, Claude) execute tool calls in parallel when they can. This means a single "buy this product" instruction could spawn two simultaneous HTTP POST requests to `/checkout` with the same `client_order_id`.

**How we caught it:** Redisson distributed locks with a 3-second wait time and 5-second lease time on the composite key `lock:agent:order:{agentId}:{clientOrderId}`. The second request fails to acquire the lock and receives `409 CONCURRENT_ORDER_IN_FLIGHT`. After the first request completes, any subsequent retry hits the idempotency check and receives the cached response.

**Design decision:** We use `tryLock()` with a timeout rather than a blocking `lock()` to ensure fast-fail behavior. The 5-second lease ensures locks are auto-released even if the process crashes.

### 💥 Failure 3: Razorpay API Downtime

**What happened:** During a test window, the Razorpay test-mode API returned intermittent 5xx errors.

**How we caught it:** The `AgentCommerceGateService` wraps the `razorpayClient.orders.create()` call in a try-catch. On failure, it writes a `GATEWAY_ERROR` state to the audit ledger with the full error message, ensuring the failure is permanently recorded. The response returns `502 BAD_GATEWAY` through the `GlobalExceptionHandler`.

**Design decision:** We chose NOT to auto-retry Razorpay calls because in a payment context, automatic retries can cause double-charges. Instead, we record the failure deterministically and let the orchestrating agent decide whether to retry with a new `client_order_id`.

### 🔐 The Hash Chain: Why It Matters

Every state transition is recorded as a SHA-256 hash-chained entry:
```
currentHash = SHA-256(previousHash + ":" + agentId + ":" + clientOrderId + ":" + amountPaise + ":" + state + ":" + createdAt)
```

This means:
- **Tamper detection:** If any historical entry is modified, the chain breaks at that point.
- **Non-repudiation:** Both the agent and merchant can independently verify the complete transaction history.
- **Regulatory compliance:** The append-only ledger satisfies audit trail requirements without external blockchain dependencies.

---

## API Reference

| Method | Endpoint | Description | Success | Error |
|--------|----------|-------------|---------|-------|
| `GET` | `/.well-known/agent-commerce.json` | AP2 discovery manifest | `200` | — |
| `GET` | `/api/v1/agent/x402/resource/{id}` | x402 pricing envelope | `402` | `400` |
| `POST` | `/api/v1/agent/x402/negotiate` | Submit counter-bid | `200` | `422` |
| `POST` | `/api/v1/agent/checkout` | Zero-trust checkout | `201` | `409` |
| `GET` | `/api/v1/agent/audit/{agentId}` | Full audit trail | `200` | — |
| `GET` | `/api/v1/agent/audit/{agentId}/verify` | Hash chain verification | `200` | — |
| `POST` | `/api/v1/webhook/razorpay` | Razorpay webhook handler | `200` | `400` |

---

## Tech Stack

| Component | Technology | Purpose |
|-----------|-----------|---------|
| Runtime | Java 21 + Spring Boot 3.3 | Clean architecture backend |
| Database | PostgreSQL 16 | Source-of-truth for pricing, policies, ledger |
| Migrations | Flyway | Deterministic schema versioning |
| Dist. Lock | Redis + Redisson | Concurrency control + idempotency |
| Payments | Razorpay Java SDK 1.4.3 | Test-mode order creation |
| Testing | JUnit 5 + Mockito | Unit tests for all failure scenarios |
| Container | Docker + Docker Compose | One-command deployment |

---

## License

Built for the Razorpay AI Buildathon 2026. All rights reserved.
