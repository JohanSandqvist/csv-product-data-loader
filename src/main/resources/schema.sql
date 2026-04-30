CREATE TABLE IF NOT EXISTS brands (
    brand VARCHAR(64) PRIMARY KEY
);

CREATE TABLE IF NOT EXISTS product_variations (
    id           BIGSERIAL    PRIMARY KEY,
    variant_id   VARCHAR(16)  NOT NULL,
    product_id   INTEGER      NOT NULL,
    size_label   VARCHAR(24)  NOT NULL,
    product_name VARCHAR(512),
    brand        VARCHAR(64)  REFERENCES brands(brand),
    brand_raw    VARCHAR(64),
    color        VARCHAR(48)  NOT NULL,
    age_group    VARCHAR(8)   NOT NULL,
    gender       VARCHAR(8)   NOT NULL,
    size_type    VARCHAR(12)  NOT NULL,
    product_type VARCHAR(192) NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_pv_variant_id  ON product_variations (variant_id);
CREATE INDEX IF NOT EXISTS idx_pv_product_id  ON product_variations (product_id);
CREATE INDEX IF NOT EXISTS idx_pv_brand       ON product_variations (brand);
