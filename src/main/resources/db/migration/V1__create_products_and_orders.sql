-- Migration de exemplo do template quickstart (`products` e `orders`).
-- Em serviços derivados: crie `V2__drop_template_examples.sql` e `V3__<schema_real>.sql`
-- (ou substitua esta `V1` no Dia 0 antes de inicializar o primeiro banco).

CREATE TABLE products (
    id UUID PRIMARY KEY,
    sku VARCHAR(64) NOT NULL,
    name VARCHAR(160) NOT NULL,
    category VARCHAR(32) NOT NULL,
    price_in_cents BIGINT NOT NULL CHECK (price_in_cents >= 0),
    currency VARCHAR(3) NOT NULL,
    stock_quantity INTEGER NOT NULL CHECK (stock_quantity >= 0),
    created_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uk_products_sku UNIQUE (sku)
);

CREATE INDEX idx_products_category_created_at_id
    ON products (category, created_at ASC, id ASC);

CREATE INDEX idx_products_created_at_id
    ON products (created_at ASC, id ASC);

CREATE TABLE orders (
    id UUID PRIMARY KEY,
    product_id UUID NOT NULL,
    product_sku VARCHAR(64) NOT NULL,
    product_name VARCHAR(160) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    unit_price_in_cents BIGINT NOT NULL CHECK (unit_price_in_cents >= 0),
    total_price_in_cents BIGINT NOT NULL CHECK (total_price_in_cents >= 0),
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);
