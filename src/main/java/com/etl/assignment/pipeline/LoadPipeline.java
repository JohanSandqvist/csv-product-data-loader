package com.etl.assignment.pipeline;

import com.etl.assignment.model.ProductVariation;
import com.etl.assignment.model.RawRow;
import com.etl.assignment.repository.BrandRepository;
import com.etl.assignment.repository.ProductVariationRepository;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FileReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class LoadPipeline {

    private static final Logger log = LoggerFactory.getLogger(LoadPipeline.class);
    private static final int BATCH_SIZE = 1_000;
    private static final Set<String> EXPECTED_HEADERS = Set.of(
            "variant_id", "product_id", "product_name", "brand",
            "color", "size_label", "age_group", "gender", "size_type", "product_type"
    );

    private final BrandNormalizer brandNormalizer;
    private final BrandRepository brandRepository;
    private final ProductVariationRepository productVariationRepository;

    public LoadPipeline(BrandNormalizer brandNormalizer,
                        BrandRepository brandRepository,
                        ProductVariationRepository productVariationRepository) {
        this.brandNormalizer = brandNormalizer;
        this.brandRepository = brandRepository;
        this.productVariationRepository = productVariationRepository;
    }

    public void run(String csvPath) {
        log.info("Starting pipeline for file: {}", csvPath);

        Map<String, Integer> brandFrequencies;
        try {
            log.info("Pass 1: collecting brand frequencies");
            brandFrequencies = collectBrandFrequencies(csvPath);
            log.info("Pass 1 complete: {} distinct brand strings found", brandFrequencies.size());
        } catch (IOException e) {
            log.error("Failed to read CSV during pass 1: {}", csvPath, e);
            throw new RuntimeException("Pipeline failed in pass 1", e);
        }

        Map<String, String> canonicalMap = brandNormalizer.buildCanonicalMap(brandFrequencies);
        Set<String> canonicalBrands = new HashSet<>(canonicalMap.values());

        try {
            brandRepository.insertAll(canonicalBrands);
        } catch (Exception e) {
            log.error("Failed to insert {} canonical brands", canonicalBrands.size(), e);
            throw new RuntimeException("Pipeline failed inserting brands", e);
        }

        LoadResult result;
        try {
            log.info("Pass 2: loading all product variations");
            result = loadProductVariations(csvPath, canonicalMap);
        } catch (IOException e) {
            log.error("Failed to read CSV during pass 2: {}", csvPath, e);
            throw new RuntimeException("Pipeline failed in pass 2", e);
        }

        log.info("Pipeline complete: {} canonical brands identified, {} rows in CSV, {} rows inserted into product_variations",
                canonicalBrands.size(), result.csvRows(), result.insertedRows());

        log.info("Pass 3: recovering missing brands from sibling rows");
        int recoveredFromVariant = productVariationRepository.recoverBrandsFromVariantId();
        int recoveredFromProduct = productVariationRepository.recoverBrandsFromProductId();
        int stillMissing = productVariationRepository.countMissingBrand();
        log.info("Pass 3 complete: {} rows recovered via variant_id, {} rows recovered via product_id, {} rows still missing brand",
                recoveredFromVariant, recoveredFromProduct, stillMissing);
    }

    private Map<String, Integer> collectBrandFrequencies(String csvPath) throws IOException {
        Map<String, Integer> frequencies = new HashMap<>();
        try (Reader reader = new FileReader(csvPath, StandardCharsets.UTF_8);
             CSVParser parser = csvFormat().parse(reader)) {
            validateHeaders(parser);
            for (CSVRecord record : parser) {
                String brand = record.get("brand");
                if (brand != null && !brand.isBlank()) {
                    frequencies.merge(brand, 1, Integer::sum);
                }
            }
        }
        return frequencies;
    }

    private static void validateHeaders(CSVParser parser) {
        Set<String> missing = new HashSet<>(EXPECTED_HEADERS);
        missing.removeAll(parser.getHeaderMap().keySet());
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("CSV is missing required columns: " + missing);
        }
    }

    private record LoadResult(int csvRows, int insertedRows) {}

    private LoadResult loadProductVariations(String csvPath, Map<String, String> canonicalMap) throws IOException {
        int csvRows = 0;
        int total = 0;
        List<ProductVariation> batch = new ArrayList<>(BATCH_SIZE);

        try (Reader reader = new FileReader(csvPath, StandardCharsets.UTF_8);
             CSVParser parser = csvFormat().parse(reader)) {

            for (CSVRecord record : parser) {
                csvRows++;
                RawRow row;
                try {
                    row = parseRow(record);
                } catch (Exception e) {
                    log.error("Failed to parse row at CSV record {}: {}", record.getRecordNumber(), e.getMessage());
                    throw new RuntimeException("Parse error at CSV record " + record.getRecordNumber(), e);
                }
                batch.add(new ProductVariation(
                        row.variantId(),
                        row.productId(),
                        row.sizeLabel(),
                        row.productName(),
                        brandNormalizer.resolve(row.brandRaw(), canonicalMap),
                        row.brandRaw(),
                        row.color(),
                        row.ageGroup(),
                        row.gender(),
                        row.sizeType(),
                        row.productType()
                ));

                if (batch.size() >= BATCH_SIZE) {
                    insertBatch(batch);
                    total += batch.size();
                    batch.clear();
                }
            }

            if (!batch.isEmpty()) {
                insertBatch(batch);
                total += batch.size();
            }
        }
        return new LoadResult(csvRows, total);
    }

    private void insertBatch(List<ProductVariation> batch) {
        try {
            productVariationRepository.insertBatch(batch);
        } catch (Exception e) {
            log.error("Failed to insert batch of {} rows into product_variations", batch.size(), e);
            throw new RuntimeException("Batch insert failed", e);
        }
    }

    private RawRow parseRow(CSVRecord record) {
        return new RawRow(
                record.get("variant_id"),
                Integer.parseInt(record.get("product_id")),
                nullIfBlank(record.get("product_name")),
                nullIfBlank(record.get("brand")),
                record.get("color"),
                record.get("size_label"),
                record.get("age_group"),
                record.get("gender"),
                record.get("size_type"),
                record.get("product_type")
        );
    }

    private static CSVFormat csvFormat() {
        return CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .build();
    }

    private static String nullIfBlank(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }
}
