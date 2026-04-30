package com.etl.assignment.repository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Set;

public class BrandRepository {

    private static final Logger log = LoggerFactory.getLogger(BrandRepository.class);

    private final JdbcTemplate jdbcTemplate;

    public BrandRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insertAll(Set<String> canonicalBrands) {
        String sql = "INSERT INTO brands (brand) VALUES (?) ON CONFLICT DO NOTHING";
        jdbcTemplate.batchUpdate(sql, canonicalBrands.stream()
                .map(b -> new Object[]{b})
                .toList());
        log.info("Inserted {} canonical brands into brands table", canonicalBrands.size());
    }
}
