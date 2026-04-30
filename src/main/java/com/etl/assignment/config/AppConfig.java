package com.etl.assignment.config;

import com.etl.assignment.pipeline.BrandNormalizer;
import com.etl.assignment.pipeline.LoadPipeline;
import com.etl.assignment.repository.BrandRepository;
import com.etl.assignment.repository.ProductVariationRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
@Import(DataSourceConfig.class)
public class AppConfig {

    @Bean
    public BrandNormalizer brandNormalizer() {
        return new BrandNormalizer();
    }

    @Bean
    public BrandRepository brandRepository(JdbcTemplate jdbcTemplate) {
        return new BrandRepository(jdbcTemplate);
    }

    @Bean
    public ProductVariationRepository productVariationRepository(JdbcTemplate jdbcTemplate) {
        return new ProductVariationRepository(jdbcTemplate);
    }

    @Bean
    public LoadPipeline loadPipeline(BrandNormalizer brandNormalizer,
                                     BrandRepository brandRepository,
                                     ProductVariationRepository productVariationRepository) {
        return new LoadPipeline(brandNormalizer, brandRepository, productVariationRepository);
    }
}
