-- ============================================================================
-- AgentPay Gateway — V1 Schema Migration
-- Deterministic, auditable schema for agentic commerce orchestration.
-- ============================================================================

-- Products: Source-of-truth for pricing. Never trust LLM-supplied prices.
CREATE TABLE products (
    id                      VARCHAR(64) PRIMARY KEY,
    name                    VARCHAR(255) NOT NULL,
    base_price_paise        BIGINT NOT NULL,
    min_margin_floor_paise  BIGINT NOT NULL,
    stock_quantity          INT NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- Merchant Spend Policies: Hard spending limits that gate every transaction.
CREATE TABLE merchant_spend_policies (
    id                          VARCHAR(64) PRIMARY KEY,
    merchant_id                 VARCHAR(64) NOT NULL,
    max_single_tx_limit_paise   BIGINT NOT NULL,
    daily_spend_cap_paise       BIGINT NOT NULL,
    is_active                   BOOLEAN DEFAULT TRUE
);

-- Agent Audit Ledger: Append-only, cryptographically chained transaction log.
CREATE TABLE agent_audit_ledger (
    id                BIGSERIAL PRIMARY KEY,
    agent_id          VARCHAR(64) NOT NULL,
    client_order_id   VARCHAR(128) NOT NULL,
    amount_paise      BIGINT NOT NULL,
    state             VARCHAR(64) NOT NULL,
    previous_hash     VARCHAR(64) NOT NULL,
    current_hash      VARCHAR(64) NOT NULL,
    razorpay_order_id VARCHAR(128),
    log_detail        TEXT,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_audit_agent ON agent_audit_ledger(agent_id);
CREATE INDEX idx_audit_order ON agent_audit_ledger(client_order_id);
CREATE INDEX idx_audit_agent_state ON agent_audit_ledger(agent_id, state);

-- ============================================================================
-- Seed Data
-- ============================================================================

INSERT INTO products (id, name, base_price_paise, min_margin_floor_paise, stock_quantity)
VALUES ('PROD_API_DATA', 'Enterprise Financial Stream API', 50000, 35000, 100);

INSERT INTO products (id, name, base_price_paise, min_margin_floor_paise, stock_quantity)
VALUES ('PROD_ANALYTICS', 'Real-Time Analytics Dashboard', 120000, 90000, 50);

INSERT INTO products (id, name, base_price_paise, min_margin_floor_paise, stock_quantity)
VALUES ('PROD_ML_MODEL', 'Pre-Trained Fraud Detection Model', 250000, 200000, 25);

INSERT INTO merchant_spend_policies (id, merchant_id, max_single_tx_limit_paise, daily_spend_cap_paise)
VALUES ('POL_DEFAULT', 'MERCHANT_RAZORPAY_TEST', 500000, 2000000);
