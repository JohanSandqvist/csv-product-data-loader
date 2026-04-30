package com.etl.assignment.repository;

import com.etl.assignment.model.ProductVariation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

public class ProductVariationRepository {

    private static final Logger log = LoggerFactory.getLogger(ProductVariationRepository.class);

    private final JdbcTemplate jdbcTemplate;

    public ProductVariationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public int recoverBrandsFromVariantId() {
        return jdbcTemplate.update("""
                UPDATE product_variations pv
                SET brand     = recovery.brand,
                    brand_raw = 'Recovered from variant_id'
                FROM (
                    SELECT variant_id, brand
                    FROM (
                        SELECT variant_id, brand,
                               ROW_NUMBER() OVER (PARTITION BY variant_id ORDER BY COUNT(*) DESC) AS rn
                        FROM product_variations
                        WHERE brand IS NOT NULL
                        GROUP BY variant_id, brand
                    ) ranked
                    WHERE rn = 1
                ) recovery
                WHERE pv.brand IS NULL
                  AND pv.variant_id = recovery.variant_id
                """);
    }

    public int recoverBrandsFromProductId() {
        return jdbcTemplate.update("""
                UPDATE product_variations pv
                SET brand     = recovery.brand,
                    brand_raw = 'Recovered from product_id'
                FROM (
                    SELECT product_id, brand
                    FROM (
                        SELECT product_id, brand,
                               ROW_NUMBER() OVER (PARTITION BY product_id ORDER BY COUNT(*) DESC) AS rn
                        FROM product_variations
                        WHERE brand IS NOT NULL
                        GROUP BY product_id, brand
                    ) ranked
                    WHERE rn = 1
                ) recovery
                WHERE pv.brand IS NULL
                  AND pv.product_id = recovery.product_id
                """);
    }

    public int countMissingBrand() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM product_variations WHERE brand IS NULL",
                Integer.class);
    }

    public void insertBatch(List<ProductVariation> batch) {
        String sql = """
                INSERT INTO product_variations
                    (variant_id, product_id, size_label, product_name, brand, brand_raw,
                     color, age_group, gender, size_type, product_type)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        jdbcTemplate.batchUpdate(sql, batch.stream()
                .map(v -> new Object[]{
                        v.variantId(),
                        v.productId(),
                        v.sizeLabel(),
                        v.productName(),
                        v.brand(),
                        v.brandRaw(),
                        v.color(),
                        v.ageGroup(),
                        v.gender(),
                        v.sizeType(),
                        v.productType()
                })
                .toList());
    }
}
