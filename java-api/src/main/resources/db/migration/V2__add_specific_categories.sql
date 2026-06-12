-- ==========================================
-- V2: Specific Categories (1:N under Categories)
-- ==========================================
CREATE TABLE specific_categories (
    specific_category_id BIGSERIAL PRIMARY KEY,
    category_id          BIGINT NOT NULL REFERENCES categories(category_id) ON DELETE CASCADE,
    name                 VARCHAR(100) NOT NULL,
    UNIQUE (category_id, name)
);

CREATE INDEX idx_specific_categories_category_id
    ON specific_categories(category_id);

ALTER TABLE products
    ADD COLUMN specific_category_id BIGINT REFERENCES specific_categories(specific_category_id) ON DELETE SET NULL;

CREATE INDEX idx_products_specific_category_id
    ON products(specific_category_id);
