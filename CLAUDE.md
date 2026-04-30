# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

```bash
# Compile and run tests
mvn test

# Run a single test class
mvn test -Dtest=BrandNormalizerTest

# Run a single test method
mvn test -Dtest=BrandNormalizerTest#ampersandSpacing_groupedTogether

# Build fat jar (output: target/csv-product-data-loader-1.0-SNAPSHOT.jar)
mvn package

# Run locally
java -jar target/csv-product-data-loader-1.0-SNAPSHOT.jar /path/to/raw_product_data.csv

# Build Docker image (requires Docker daemon running)
mvn package jib:dockerBuild

# Run via Docker
docker run \
  -e DB_HOST=localhost -e DB_PORT=5432 \
  -e DB_NAME=catalog -e DB_USER=app -e DB_PASSWORD=secret \
  -v /local/data:/data \
  csv-product-data-loader /data/raw_product_data.csv
```

DB connection is configured entirely via environment variables (`DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`). The CSV file path is passed as `args[0]`.

## Architecture

This is a one-shot ETL pipeline: reads a 3.1M-row product catalog CSV and loads it into PostgreSQL. **No Spring Boot** — beans are wired manually in `AppConfig` and `DataSourceConfig`.

### Database schema

Two tables only (`src/main/resources/schema.sql`):

- **`brands`** — canonical brand strings, PK is the brand name itself
- **`product_variations`** — all 3.1M rows loaded as-is (all locales kept, no deduplication). `brand_raw` holds the verbatim CSV value. `brand` is a nullable FK to `brands`.

`size_type` column from the CSV is dropped (constant `"regular"` across all rows). `variant_id` is not a PK — the same variant appears up to 31 times for different locales.

### Pipeline execution (`LoadPipeline`)

Two sequential passes over the CSV file:

1. **Pass 1** — streams all rows, collects `brand_raw → row_count` frequency map. No rows are held in memory beyond this map.
2. **Brand resolution** — `BrandNormalizer.buildCanonicalMap()` groups raw brand strings and picks the highest-frequency variant per group as canonical. Results in `Map<strippedRaw, canonical>`.
3. **Brand insert** — canonical brands written to `brands` table before variations (FK order).
4. **Pass 2** — streams all rows again, resolves each `brand_raw` to its canonical form via the map, batch-inserts into `product_variations` (1,000 rows per `batchUpdate` call).

### Brand normalisation (`BrandNormalizer`)

The grouping key used to cluster raw brand variants is: strip whitespace → normalise apostrophes (U+2019 → U+0027) → lowercase → collapse surrounding whitespace for `& + . - _`. The grouping key is only used for comparison; the stored canonical string is always the original (stripped) highest-frequency raw value.

Brands whose stripped form consists entirely of `?` characters are considered mojibake (encoding corruption). Their `brand_raw` is preserved in `product_variations` but `brand` FK is set to NULL — they are not inserted into `brands`.

### Spring wiring

`Main` bootstraps `AnnotationConfigApplicationContext(AppConfig.class)`. `AppConfig` imports `DataSourceConfig` and manually declares all beans. There is no component scanning.
