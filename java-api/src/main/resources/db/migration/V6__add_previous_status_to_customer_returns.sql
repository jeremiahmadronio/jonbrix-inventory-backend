ALTER TABLE customer_returns
    ADD COLUMN IF NOT EXISTS previous_status VARCHAR(30);
