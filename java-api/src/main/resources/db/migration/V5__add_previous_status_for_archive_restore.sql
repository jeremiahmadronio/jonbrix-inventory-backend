ALTER TABLE purchase_orders
    ADD COLUMN IF NOT EXISTS previous_status VARCHAR(30);

ALTER TABLE supplier_returns
    ADD COLUMN IF NOT EXISTS previous_status VARCHAR(30);
