CREATE TABLE IF NOT EXISTS customer_orders (
  order_id VARCHAR(80) PRIMARY KEY, customer_id VARCHAR(120) NOT NULL,
  amount_mad INTEGER NOT NULL CHECK (amount_mad >= 0), status VARCHAR(40) NOT NULL,
  item_condition VARCHAR(80), updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS refund_requests (
  order_id VARCHAR(80) PRIMARY KEY REFERENCES customer_orders(order_id),
  customer_id VARCHAR(120) NOT NULL, amount_mad INTEGER NOT NULL,
  reason TEXT NOT NULL, status VARCHAR(40) NOT NULL,
  idempotency_key VARCHAR(140) NOT NULL UNIQUE,
  requested_at TIMESTAMPTZ NOT NULL DEFAULT now(), approved_by VARCHAR(120),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS human_escalations (
  conversation_id VARCHAR(140) PRIMARY KEY, customer_id VARCHAR(120),
  reason VARCHAR(240) NOT NULL, status VARCHAR(30) NOT NULL DEFAULT 'OPEN',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(), resolved_by VARCHAR(120)
);
CREATE TABLE IF NOT EXISTS agentdesk_metrics (
  id BIGSERIAL PRIMARY KEY, conversation_id VARCHAR(140), agent VARCHAR(40),
  outcome VARCHAR(50), estimated_cost_usd NUMERIC(12,6) NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS customer_notifications (
  id BIGSERIAL PRIMARY KEY, order_id VARCHAR(80) NOT NULL,
  customer_id VARCHAR(120) NOT NULL, message TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
