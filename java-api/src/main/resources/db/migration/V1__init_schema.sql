-- ==========================================
-- 1. AUTH & RBAC
-- ==========================================
CREATE TABLE roles (
    role_id     BIGSERIAL PRIMARY KEY,
    role_name   VARCHAR(100) NOT NULL UNIQUE,
    description TEXT
);

CREATE TABLE permissions (
    permission_id BIGSERIAL PRIMARY KEY,
    module_name   VARCHAR(100) NOT NULL,
    action_name   VARCHAR(50)  NOT NULL,
    UNIQUE (module_name, action_name)
);

CREATE TABLE role_permissions (
    role_id       BIGINT NOT NULL REFERENCES roles(role_id) ON DELETE CASCADE,
    permission_id BIGINT NOT NULL REFERENCES permissions(permission_id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE users (
    user_id               BIGSERIAL PRIMARY KEY,
    username              VARCHAR(100) NOT NULL,
    full_name             VARCHAR(255) NOT NULL,
    employee_code         VARCHAR(50)  UNIQUE,
    email                 VARCHAR(255) UNIQUE,
    address               TEXT,
    password_hash         VARCHAR(255) NOT NULL,
    role_id               BIGINT NOT NULL REFERENCES roles(role_id),
    avatar_url            TEXT,
    is_active             BOOLEAN NOT NULL DEFAULT TRUE,
    must_change_password  BOOLEAN NOT NULL DEFAULT FALSE,
    failed_attempts       INT NOT NULL DEFAULT 0,
    totp_enabled          BOOLEAN NOT NULL DEFAULT FALSE,
    totp_secret           VARCHAR(255),
    current_session_token VARCHAR(255),
    session_last_active   TIMESTAMPTZ,
    session_device_info   TEXT,
    last_login_at         TIMESTAMPTZ,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at            TIMESTAMPTZ,
    purged_at             TIMESTAMPTZ
);

CREATE TABLE user_settings (
    user_id       BIGINT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    setting_key   VARCHAR(100) NOT NULL,
    setting_value VARCHAR(255) NOT NULL,
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, setting_key)
);

-- ==========================================
-- 2. CATALOG & SUPPLIERS
-- ==========================================
CREATE TABLE categories (
    category_id        BIGSERIAL PRIMARY KEY,
    category_name      VARCHAR(100) NOT NULL UNIQUE,
    parent_category_id BIGINT REFERENCES categories(category_id) ON DELETE SET NULL,
    is_active          BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE suppliers (
    supplier_id    BIGSERIAL PRIMARY KEY,
    supplier_name  VARCHAR(255) NOT NULL,
    address        TEXT,
    email          VARCHAR(255),
    contact_number VARCHAR(255),
    status         VARCHAR(30) NOT NULL DEFAULT 'Active',
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at     TIMESTAMPTZ,
    purged_at      TIMESTAMPTZ
);

CREATE TABLE products (
    product_id          BIGSERIAL PRIMARY KEY,
    sku                 VARCHAR(100) NOT NULL,
    product_name        VARCHAR(255) NOT NULL,
    category_id         BIGINT NOT NULL REFERENCES categories(category_id),
    supplier_id         BIGINT REFERENCES suppliers(supplier_id) ON DELETE SET NULL,
    unit_price          NUMERIC(12, 2) NOT NULL CHECK (unit_price >= 0),
    pos_price           NUMERIC(12, 2) NOT NULL CHECK (pos_price >= 0),
    unit_of_measurement VARCHAR(30) NOT NULL DEFAULT 'PCS',
    is_service          BOOLEAN NOT NULL DEFAULT FALSE,
    status              VARCHAR(30) NOT NULL DEFAULT 'Active',
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at          TIMESTAMPTZ,
    purged_at           TIMESTAMPTZ
);

CREATE TABLE product_price_history (
    history_id BIGSERIAL PRIMARY KEY,
    product_id BIGINT NOT NULL REFERENCES products(product_id) ON DELETE CASCADE,
    old_price  NUMERIC(12, 2),
    new_price  NUMERIC(12, 2) NOT NULL,
    changed_by BIGINT REFERENCES users(user_id) ON DELETE SET NULL,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ==========================================
-- 3. INVENTORY & TRACEABILITY
-- ==========================================
CREATE TABLE inventory (
    inventory_id  BIGSERIAL PRIMARY KEY,
    product_id    BIGINT NOT NULL UNIQUE REFERENCES products(product_id) ON DELETE CASCADE,
    quantity      INT NOT NULL DEFAULT 0,
    expected      INT NOT NULL DEFAULT 0,
    actual        INT NOT NULL DEFAULT 0,
    reorder_level INT NOT NULL DEFAULT 10,
    status        VARCHAR(30) NOT NULL DEFAULT 'Active',
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at    TIMESTAMPTZ,
    purged_at     TIMESTAMPTZ
);

CREATE TABLE inventory_stock_events (
    event_id        BIGSERIAL PRIMARY KEY,
    inventory_id    BIGINT NOT NULL REFERENCES inventory(inventory_id) ON DELETE RESTRICT,
    event_type      VARCHAR(50) NOT NULL,
    quantity_before INT NOT NULL,
    quantity_after  INT NOT NULL,
    actual_before   INT NOT NULL,
    actual_after    INT NOT NULL,
    reference_type  VARCHAR(50),
    reference_id    VARCHAR(50),
    reason          TEXT,
    created_by      BIGINT REFERENCES users(user_id) ON DELETE SET NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ==========================================
-- 4. PURCHASING & STOCK RECEIPTS
-- ==========================================
CREATE TABLE purchase_orders (
    order_id          BIGSERIAL PRIMARY KEY,
    order_code        VARCHAR(50) NOT NULL UNIQUE,
    supplier_id       BIGINT NOT NULL REFERENCES suppliers(supplier_id),
    created_by        BIGINT REFERENCES users(user_id) ON DELETE SET NULL,
    status            VARCHAR(30) NOT NULL DEFAULT 'Pending',
    expected_delivery DATE,
    notes             TEXT,
    voided_by         BIGINT REFERENCES users(user_id) ON DELETE SET NULL,
    voided_at         TIMESTAMPTZ,
    void_reason       TEXT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at        TIMESTAMPTZ,
    purged_at         TIMESTAMPTZ
);

CREATE TABLE purchase_order_items (
    item_id         BIGSERIAL PRIMARY KEY,
    order_id        BIGINT NOT NULL REFERENCES purchase_orders(order_id) ON DELETE CASCADE,
    product_id      BIGINT NOT NULL REFERENCES products(product_id),
    quantity        INT NOT NULL CHECK (quantity > 0),
    unit_price      NUMERIC(12, 2) NOT NULL CHECK (unit_price >= 0),
    purchase_unit   VARCHAR(30) NOT NULL DEFAULT 'PCS',
    conversion_rate INT NOT NULL DEFAULT 1 CHECK (conversion_rate > 0)
);

CREATE TABLE stock_receipts (
    receipt_id           BIGSERIAL PRIMARY KEY,
    order_id             BIGINT NOT NULL REFERENCES purchase_orders(order_id) ON DELETE RESTRICT,
    receipt_number       VARCHAR(100) NOT NULL,
    actual_received_date DATE NOT NULL DEFAULT CURRENT_DATE,
    idempotency_key      UUID UNIQUE,
    notes                TEXT,
    received_by          BIGINT REFERENCES users(user_id) ON DELETE SET NULL,
    recorded_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE stock_receipt_items (
    receipt_item_id   BIGSERIAL PRIMARY KEY,
    receipt_id        BIGINT NOT NULL REFERENCES stock_receipts(receipt_id) ON DELETE CASCADE,
    po_item_id        BIGINT NOT NULL REFERENCES purchase_order_items(item_id) ON DELETE RESTRICT,
    quantity_received INT NOT NULL CHECK (quantity_received >= 0),
    damaged_quantity  INT NOT NULL DEFAULT 0 CHECK (damaged_quantity >= 0),
    actual_unit_cost  NUMERIC(12, 2) NOT NULL CHECK (actual_unit_cost >= 0)
);

-- ==========================================
-- 5. POS, SALES, MECHANICS & PAYMENTS
-- ==========================================
CREATE TABLE pos_terminals (
    terminal_id   BIGSERIAL PRIMARY KEY,
    terminal_name VARCHAR(100) NOT NULL UNIQUE,
    location      VARCHAR(255),
    status        VARCHAR(30) NOT NULL DEFAULT 'Active'
);

CREATE TABLE customers (
    customer_id    BIGSERIAL PRIMARY KEY,
    full_name      VARCHAR(255) NOT NULL,
    contact_number VARCHAR(255),
    address        TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at     TIMESTAMPTZ,
    purged_at      TIMESTAMPTZ
);

CREATE TABLE mechanics (
    mechanic_id         BIGSERIAL PRIMARY KEY,
    full_name           VARCHAR(255) NOT NULL,
    earnings_adjustment NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    status              VARCHAR(30) NOT NULL DEFAULT 'Active',
    deleted_at          TIMESTAMPTZ,
    purged_at           TIMESTAMPTZ
);

CREATE TABLE sales (
    invoice_id      BIGSERIAL PRIMARY KEY,
    invoice_date    DATE NOT NULL DEFAULT CURRENT_DATE,
    customer_id     BIGINT REFERENCES customers(customer_id) ON DELETE SET NULL,
    user_id         BIGINT REFERENCES users(user_id) ON DELETE SET NULL,
    pos_terminal_id BIGINT REFERENCES pos_terminals(terminal_id) ON DELETE SET NULL,
    tax_amount      NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    service_charge  NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    status          VARCHAR(30) NOT NULL DEFAULT 'Completed'
                    CHECK (status IN ('Completed', 'Voided')),
    voided_by       BIGINT REFERENCES users(user_id) ON DELETE SET NULL,
    voided_at       TIMESTAMPTZ,
    void_reason     TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE sold_items (
    sold_item_id           BIGSERIAL PRIMARY KEY,
    invoice_id             BIGINT NOT NULL REFERENCES sales(invoice_id) ON DELETE RESTRICT,
    product_id             BIGINT NOT NULL REFERENCES products(product_id),
    mechanic_id            BIGINT REFERENCES mechanics(mechanic_id) ON DELETE SET NULL,
    quantity               INT NOT NULL CHECK (quantity > 0),
    unit_price             NUMERIC(12, 2) NOT NULL CHECK (unit_price >= 0),
    mechanic_payout_status VARCHAR(30) DEFAULT 'Unpaid'
);

CREATE TABLE payments (
    payment_id         BIGSERIAL PRIMARY KEY,
    invoice_id         BIGINT NOT NULL REFERENCES sales(invoice_id) ON DELETE RESTRICT,
    amount_paid        NUMERIC(12, 2) NOT NULL CHECK (amount_paid >= 0),
    cash_received      NUMERIC(12, 2),
    payment_method     VARCHAR(50) NOT NULL,
    payment_status     VARCHAR(30) NOT NULL DEFAULT 'Paid',
    paymongo_source_id VARCHAR(255),
    paid_at            TIMESTAMPTZ DEFAULT NOW(),
    CHECK (cash_received IS NULL OR cash_received >= amount_paid)
);

CREATE TABLE mechanic_payouts (
    payout_id    BIGSERIAL PRIMARY KEY,
    mechanic_id  BIGINT NOT NULL REFERENCES mechanics(mechanic_id) ON DELETE RESTRICT,
    amount       NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    processed_by BIGINT REFERENCES users(user_id) ON DELETE SET NULL,
    notes        TEXT,
    payout_date  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ==========================================
-- 6. RETURNS
-- ==========================================
CREATE TABLE supplier_returns (
    return_id        BIGSERIAL PRIMARY KEY,
    supplier_id      BIGINT NOT NULL REFERENCES suppliers(supplier_id),
    status           VARCHAR(30) NOT NULL DEFAULT 'Pending',
    reason           TEXT NOT NULL DEFAULT '',
    bypass_inventory BOOLEAN NOT NULL DEFAULT FALSE,
    approved_by      BIGINT REFERENCES users(user_id) ON DELETE SET NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    resolved_at      TIMESTAMPTZ,
    deleted_at       TIMESTAMPTZ,
    purged_at        TIMESTAMPTZ
);

CREATE TABLE supplier_return_items (
    item_id    BIGSERIAL PRIMARY KEY,
    return_id  BIGINT NOT NULL REFERENCES supplier_returns(return_id) ON DELETE CASCADE,
    product_id BIGINT NOT NULL REFERENCES products(product_id),
    quantity   INT NOT NULL CHECK (quantity > 0)
);

CREATE TABLE customer_returns (
    return_id     BIGSERIAL PRIMARY KEY,
    rma_number    VARCHAR(50) NOT NULL UNIQUE,
    invoice_id    BIGINT NOT NULL REFERENCES sales(invoice_id),
    return_date   DATE NOT NULL DEFAULT CURRENT_DATE,
    return_type   VARCHAR(50) NOT NULL,
    status        VARCHAR(30) NOT NULL DEFAULT 'Pending',
    reason        TEXT,
    refund_amount NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at    TIMESTAMPTZ,
    purged_at     TIMESTAMPTZ
);

CREATE TABLE customer_return_items (
    item_id      BIGSERIAL PRIMARY KEY,
    return_id    BIGINT NOT NULL REFERENCES customer_returns(return_id) ON DELETE CASCADE,
    product_id   BIGINT NOT NULL REFERENCES products(product_id),
    quantity     INT NOT NULL CHECK (quantity > 0),
    is_defective BOOLEAN NOT NULL DEFAULT FALSE,
    is_damaged   BOOLEAN NOT NULL DEFAULT FALSE
);

-- ==========================================
-- 7. OPERATIONS, AUDIT & ANALYTICS CACHE
-- ==========================================
CREATE TABLE expenses (
    expense_id   BIGSERIAL PRIMARY KEY,
    amount       NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    description  TEXT NOT NULL,
    expense_date DATE NOT NULL DEFAULT CURRENT_DATE,
    recorded_by  BIGINT REFERENCES users(user_id) ON DELETE SET NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at   TIMESTAMPTZ,
    purged_at    TIMESTAMPTZ
);

CREATE TABLE notifications (
    notification_id BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    type            VARCHAR(50) NOT NULL,
    title           VARCHAR(150) NOT NULL,
    message         TEXT NOT NULL,
    link            VARCHAR(255),
    is_read         BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE audit_logs (
    log_id      BIGSERIAL PRIMARY KEY,
    user_id     BIGINT REFERENCES users(user_id) ON DELETE SET NULL,
    action      VARCHAR(100) NOT NULL,
    entity_type VARCHAR(100),
    entity_id   BIGINT,
    details     TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE system_settings (
    setting_key   VARCHAR(100) PRIMARY KEY,
    setting_value TEXT NOT NULL,
    description   TEXT,
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE analytics_model_cache (
    model_key          VARCHAR(100) PRIMARY KEY,
    payload            JSONB NOT NULL DEFAULT '{}'::jsonb,
    next_scheduled_run TIMESTAMPTZ
);

CREATE TABLE analytics_model_runs (
    run_id       BIGSERIAL PRIMARY KEY,
    model_key    VARCHAR(100) NOT NULL REFERENCES analytics_model_cache(model_key) ON DELETE CASCADE,
    model_engine VARCHAR(30) NOT NULL DEFAULT 'prophet',
    status       VARCHAR(30) NOT NULL,
    message      TEXT NOT NULL DEFAULT '',
    started_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    finished_at  TIMESTAMPTZ,
    duration_ms  INT
);

-- ==========================================
-- 8. VIEWS (computed values, not stored)
-- ==========================================
CREATE VIEW v_sales_summary AS
SELECT t.*,
       CASE
           WHEN t.status = 'Voided' THEN 'Voided'
           WHEN t.total_amount > 0 AND t.total_paid >= t.total_amount THEN 'Paid'
           WHEN t.total_paid > 0 THEN 'Partial'
           ELSE 'Unpaid'
       END AS payment_status
FROM (
    SELECT s.*,
           COALESCE(i.subtotal, 0) AS subtotal_amount,
           COALESCE(i.subtotal, 0) + s.tax_amount + s.service_charge AS total_amount,
           COALESCE(p.paid, 0) AS total_paid
    FROM sales s
    LEFT JOIN (
        SELECT invoice_id, SUM(quantity * unit_price) AS subtotal
        FROM sold_items GROUP BY invoice_id
    ) i ON i.invoice_id = s.invoice_id
    LEFT JOIN (
        SELECT invoice_id, SUM(amount_paid) AS paid
        FROM payments WHERE payment_status = 'Paid' GROUP BY invoice_id
    ) p ON p.invoice_id = s.invoice_id
) t;

CREATE VIEW v_sold_items AS
SELECT si.*, si.quantity * si.unit_price AS line_total
FROM sold_items si;

CREATE VIEW v_payments AS
SELECT p.*, p.cash_received - p.amount_paid AS change_amount
FROM payments p;

CREATE VIEW v_purchase_order_items AS
SELECT poi.*,
       COALESCE(SUM(sri.quantity_received), 0) AS received_quantity,
       COALESCE(SUM(sri.damaged_quantity), 0)  AS damage_count
FROM purchase_order_items poi
LEFT JOIN stock_receipt_items sri ON sri.po_item_id = poi.item_id
GROUP BY poi.item_id;

CREATE VIEW v_analytics_model_status AS
SELECT c.model_key, c.payload, c.next_scheduled_run,
       r.model_engine,
       COALESCE(r.status, 'not_trained') AS status,
       COALESCE(r.message, '') AS message,
       r.finished_at AS last_trained_at,
       r.duration_ms AS training_duration_ms
FROM analytics_model_cache c
LEFT JOIN LATERAL (
    SELECT * FROM analytics_model_runs
    WHERE model_key = c.model_key
    ORDER BY started_at DESC LIMIT 1
) r ON TRUE;

-- ==========================================
-- 9. PERFORMANCE INDEXES
-- ==========================================
CREATE INDEX idx_users_role_id             ON users(role_id);
CREATE INDEX idx_products_category_id      ON products(category_id);
CREATE INDEX idx_products_supplier_id      ON products(supplier_id);
CREATE INDEX idx_po_supplier_id            ON purchase_orders(supplier_id);
CREATE INDEX idx_sales_invoice_date        ON sales(invoice_date);
CREATE INDEX idx_sales_user_id             ON sales(user_id);
CREATE INDEX idx_sold_items_invoice_id     ON sold_items(invoice_id);
CREATE INDEX idx_sold_items_product_id     ON sold_items(product_id);
CREATE INDEX idx_sold_items_mechanic_id    ON sold_items(mechanic_id);
CREATE INDEX idx_payments_invoice_id       ON payments(invoice_id);
CREATE INDEX idx_stock_events_inventory_id ON inventory_stock_events(inventory_id);
CREATE INDEX idx_receipts_order_id         ON stock_receipts(order_id);
CREATE INDEX idx_receipt_items_receipt_id  ON stock_receipt_items(receipt_id);
CREATE INDEX idx_receipt_items_po_item_id  ON stock_receipt_items(po_item_id);
CREATE INDEX idx_model_runs_key_started    ON analytics_model_runs(model_key, started_at DESC);
CREATE INDEX idx_notifications_user_unread ON notifications(user_id, is_read);
CREATE INDEX idx_audit_logs_created_at     ON audit_logs(created_at DESC);
CREATE UNIQUE INDEX uq_users_username_active ON users(username) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX uq_products_sku_active ON products(sku) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX uq_suppliers_supplier_name_active ON suppliers(supplier_name) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX uq_mechanics_full_name_active ON mechanics(full_name) WHERE deleted_at IS NULL;
