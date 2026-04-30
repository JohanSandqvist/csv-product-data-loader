# Product Catalog Data Analysis

## Source File

- **File:** `raw_product_data.csv`
- **Size:** ~399 MB
- **Total rows:** 3,097,606
- **Columns:** 10

---

## Dataset Overview

| Metric | Value |
| --- | --- |
| Total rows | 3,097,606 |
| Exact duplicate rows | 0 |
| Unique `variant_id` values | 1,090,941 |
| Unique `product_id` values | 284,650 |
| Unique brand strings | 943 |
| Canonical brands (case-insensitive, trimmed) | ~731 |

The raw row count is inflated approximately 3x by multi-locale translations. The true catalog contains ~1,090,941 product variations across ~284,650 products.

---

## Initial Target Schema

The data is to be loaded into three tables:

- **`brands`** — canonical brand list, proposed PK: `brand`
- **`products`** — all products with FK to `brands`, proposed PK: `product_id`
- **`product_variations`** — all variations with FK to `products`, proposed PK: `variant_id`

---

## Critical Structural Finding: Multi-Locale Row Duplication

The CSV contains the same product variant repeated across multiple languages/locales. A single `variant_id` can appear up to 31 times, each with translated values for `product_name`, `color`, `size_label`, and `product_type`. Languages observed include English, German, French, Spanish, Italian, Portuguese, Russian, Japanese, Korean, and Chinese.

### Locale multiplier distribution

| Rows per variant_id | Count of variant_ids |
| --- | --- |
| 1 | 674,049 |
| 2 | 147,629 |
| 3 | 68,754 |
| 4 | 22,255 |
| 5 | 11,322 |
| 6–9 | 33,036 |
| 10–12 | 112,819 |
| 13–31 | 21,077 |

### Columns affected by locale translations

- `product_name` — fully translated
- `color` — fully translated (e.g., Black / Schwarz / 블랙 / ブラック / 黑色 / черный / nero / noir / negro / Preto)
- `size_label` — partially translated (e.g., One Size / Einheitsgröße / ワンサイズ / 균码 / Taglia unica / Taille unique / Talla única)
- `product_type` — fully translated (e.g., Clothing > Shorts > Mini Shorts / Kleidung > Shorts > Mini-Shorts)
- `gender` — inconsistent across locales for 21,653 product_ids (typically Female ↔ Unisex)

### Columns NOT affected by locale

- `variant_id`, `product_id`, `brand`, `age_group`, `size_type` — consistent across locale rows

### Pipeline implication

The pipeline must deduplicate to a single canonical locale per variant before loading into the target schema. English is the largest single locale, covering ~1,480,815 rows. Alternatively, translations could be stored in a separate table.

---

## Column-Level Analysis

### variant_id

| Property | Value |
| --- | --- |
| Format | `digits-digits` (e.g., `15972101-21`) |
| Format consistency | 100% — all 3,097,606 values match `^\d+-\d+$` |
| Length range | 10–11 characters |
| Nulls | 0 |
| Unique values | 1,090,941 |
| Maps to multiple product_ids | **No** — 0 conflicts. Mapping is clean. |

**Issue:** Not unique per row (up to 31 locale duplicates per variant_id). Must deduplicate before using as PK.

### product_id

| Property | Value |
| --- | --- |
| Format | Pure 8-digit integer |
| Numeric range | 10,100,312 – 19,701,246 |
| Nulls | 0 |
| Unique values | 284,650 |

**Issue:** 32,621 product_ids have more than one raw brand string. After case-insensitive trimmed comparison, 6,858 product_ids still map to semantically different brands. See Brand section below.

### product_name

| Property | Value |
| --- | --- |
| Nulls | 4 (across 2 product_ids, all Alexander McQueen) |
| Unique values | 413,532 |
| Length: min / median / max | 1 / 23 / 315 |
| p95 / p99 | 38 / 47 |

**Quality issues affecting \~9,049 product\_ids (\~30,004 rows):**

| Issue | Unique PIDs | Rows | Description |
| --- | --- | --- | --- |
| Category/material data leak | 1,157 | 4,271 | Names contain `->` separator with material taxonomy appended (e.g., `ALEXANDER MCQUEEN 505613WHRA1 NOIR Leather/Fur/Exotic Skins->Calf Leather`). ~946 of these also embed a product SKU in the name field. |
| Very short names (≤5 chars) | 7,843 | 25,540 | Names like `Top`, `shirt`, or CJK strings of 3–5 chars. Most are CJK locale translations where names are inherently shorter, but ~40 PIDs have only a generic/color-based name even in English. |
| Full descriptions embedded | 39 | 123 | Product name field contains entire marketing descriptions (up to 315 chars) with truncation artifacts. Example: `skull pulloIncorporate Alexander McQueen's signature skull motif into everyday looks...ver` — a corrupted concatenation of `pullover` with a description spliced in. |
| CamelCase concatenation | 50 | 203 | Two strings joined without separator creating mid-word caps. Example: `Yeezy Boost 350 V2 InfantYeezy Boost 350 V2 Infant "Synth"` (duplicated and glued together). |

### brand

| Property | Value |
| --- | --- |
| Nulls | 3,423 rows across 1,087 product_ids |
| Unique raw strings | 943 |
| Unique (case-insensitive, trimmed) | ~731 |
| Length: min / max | 2 / 48 |

See dedicated Brand Analysis section below.

### color

| Property | Value |
| --- | --- |
| Nulls | 0 |
| Unique values | 1,326 |
| Length: min / max | 1 / 36 |

Heavily affected by locale translations. 271,720 variant_ids have more than one color string across locale rows. Some values are compound descriptions (e.g., `TROPICAL GREEN/MIDNIGHT JUNGLE/WHITE`) or contain duplicated content within the cell (e.g., `0193-1106 BLACK 0193-1106 BLACK`).

### size_label

| Property | Value |
| --- | --- |
| Nulls | 0 |
| Unique values | 1,432 |
| Length: min / max | 1 / 18 |

Format categories observed:

- Standard letter sizes: S, M, L, XL, XXS, XXL, etc. (10 unique values)
- Numeric + region code: `40 IT`, `38 FR`, `8 US`, etc. (222 unique values)
- "One Size" in multiple languages (5 unique values)
- Decimal + unit: `53.8 MM` (172 unique values)
- Pure numeric (48 unique values)

### age_group

| Property | Value |
| --- | --- |
| Nulls | 0 |
| Values | `Adult` (2,961,858 rows), `Kids` (135,748 rows) |

Clean. No issues.

### gender

| Property | Value |
| --- | --- |
| Nulls | 0 |
| Values | `Female` (1,754,717), `Male` (1,038,058), `Unisex` (304,831) |

**Issue:** 21,653 product_ids have inconsistent gender across locale rows (typically Female ↔ Unisex).

### size_type

| Property | Value |
| --- | --- |
| Nulls | 0 |
| Values | `regular` (3,097,606 — 100% of rows) |

Constant column. No analytical value. Candidate for exclusion from target schema.

### product_type

| Property | Value |
| --- | --- |
| Nulls | 0 |
| Unique values | 5,884 |
| Length: min / max | 5 / 125 |
| Hierarchy depth | 1 to 3 levels, delimited by ` > ` |

Depth distribution: 334 rows at depth 1, 925,059 at depth 2, 2,172,213 at depth 3. Fully translated across locales.

---

## Brand Analysis

### Case inconsistency

208 brands exist in multiple casing variants. The ALL-CAPS variant is consistently the minority. Examples:

| Dominant form (row count) | ALL-CAPS form (row count) |
| --- | --- |
| Acne Studios (91,303) | ACNE STUDIOS (3,589) |
| Alexander McQueen (298,400) | ALEXANDER MCQUEEN (5,477) |
| AMI Paris (103,959) | Ami Paris (15,773) |
| A-COLD-WALL* (25,342) | A-Cold-Wall* (4,410) |
| AMIRI (57,371) | Amiri (17,706) |

Some brands have three variants (e.g., `1017 ALYX 9SM` / `1017 Alyx 9Sm` / `1017 Alyx 9SM`; `Alexander McQueen Eyewear` / `Alexander Mcqueen Eyewear` / `ALEXANDER MCQUEEN EYEWEAR`).

**Canonicalization rule:** strip whitespace → group by lowercased name → select the variant with the most rows as canonical.

### Whitespace issues

1,743 rows across 12 brand strings have leading or trailing whitespace. Examples: `' GENERAL SLEEP'`, `'AKANSHA SETHI '`, `'(di)vision '`. Resolved by `.strip()`.

### Ampersand spacing variants

`Apples & Figs` (154 rows) vs `Apples&Figs` (14 rows) — with and without spaces around `&`. Needs normalization rule.

### Semantic brand conflicts (same product_id, different brand meaning)

6,858 product_ids map to more than one brand even after case-insensitive trimmed comparison. These break down into:

| Category | PIDs | Description | Examples |
| --- | --- | --- | --- |
| Sub-brand overlap | ~4,814 | One brand name contains the other | `Adidas` vs `Adidas Originals`; `Alexander McQueen` vs `Alexander McQueen Kids` |
| Brand name evolution | ~1,961 | Same entity, different names | `AMI Alexandre Mattiussi` vs `AMI Paris`; `AG Jeans` vs `AG Jenas` (typo) |
| Pre-Owned / Vintage labeling | ~83 | Different suffix on same base brand | `Alaïa Pre-Owned` vs `Alaïa Vintage` |

**Pipeline implication:** A resolution strategy is required before the `products` → `brands` FK can be enforced. Options: majority vote per product_id, preference hierarchy, or manual mapping table.

### Missing brand data

- 3,423 rows across 1,087 product_ids have null brand.
- Of those 1,087 PIDs, only **103** have a brand recoverable from other rows with the same product_id.
- The remaining **984 PIDs have no brand anywhere in the dataset** — this breaks the FK from `products` to `brands`.
- These will need a default/unknown brand placeholder or manual enrichment.

---

## Relational Integrity Summary

| Check | Status | Detail |
| --- | --- | --- |
| `variant_id` → `product_id` | **Clean** | Zero variant_ids map to multiple product_ids |
| `variant_id` uniqueness | **Fails** | Up to 31 locale rows per variant_id. Must deduplicate. |
| `product_id` → single brand | **Fails** | 6,858 PIDs have >1 brand (case-insensitive). 32,621 PIDs if case-sensitive. |
| `product_name` completeness | **Near-complete** | 4 nulls (recoverable from sibling locale rows) |
| `brand` completeness | **Fails** | 984 PIDs have no brand in any row. 103 PIDs recoverable from siblings. |
| `gender` consistency per product | **Fails** | 21,653 PIDs have inconsistent gender across locale rows |

---

## Postgres Staging Table

For loading the CSV as-is before transformation:

```sql
CREATE TABLE staging_raw_products (
    variant_id    VARCHAR(16)   NOT NULL,
    product_id    INTEGER       NOT NULL,
    size_label    VARCHAR(24)   NOT NULL,
    product_name  VARCHAR(512),
    brand         VARCHAR(64),
    color         VARCHAR(48)   NOT NULL,
    age_group     VARCHAR(8)    NOT NULL,
    gender        VARCHAR(8)    NOT NULL,
    size_type     VARCHAR(12)   NOT NULL,
    product_type  VARCHAR(192)  NOT NULL
);
```

No PK or unique constraints at staging level — these are applied after deduplication into the target schema.

| Column | Postgres Type | Nullable | Rationale |
| --- | --- | --- | --- |
| `variant_id` | `VARCHAR(16)` | NOT NULL | 10–11 chars, contains hyphen so not integer |
| `product_id` | `INTEGER` | NOT NULL | 8-digit integer, range 10.1M–19.7M |
| `size_label` | `VARCHAR(24)` | NOT NULL | Max observed: 18 chars |
| `product_name` | `VARCHAR(512)` | NULLABLE | Max observed: 315 chars (anomaly), median 23 |
| `brand` | `VARCHAR(64)` | NULLABLE | Max observed: 48 chars, 3,423 nulls |
| `color` | `VARCHAR(48)` | NOT NULL | Max observed: 36 chars |
| `age_group` | `VARCHAR(8)` | NOT NULL | Only `Adult` / `Kids` |
| `gender` | `VARCHAR(8)` | NOT NULL | Only `Female` / `Male` / `Unisex` |
| `size_type` | `VARCHAR(12)` | NOT NULL | Constant `regular` — candidate for exclusion |
| `product_type` | `VARCHAR(192)` | NOT NULL | Max observed: 125 chars |

---

## Pipeline Recommendations

1. **Deduplicate locales** — select a single canonical locale per variant (English is the largest at ~1.48M rows) or design a separate translations table.
2. **Brand normalization** — strip whitespace, resolve case variants (prefer the highest-row-count form), normalize ampersand spacing, and build a mapping table for the ~6,858 semantic conflicts.
3. **Handle 984 orphan product\_ids** with no brand in any row — assign a default/unknown brand or enrich manually.
4. **Resolve gender inconsistencies** across locales for 21,653 products before loading into the products table.
5. **Clean product\_name outliers** — strip category/material data leaked via `->` separator (~1,157 PIDs), fix CamelCase concatenation artifacts (~50 PIDs), and handle description-embedded names (~39 PIDs).
6. **Drop \****`size_type`** — constant `regular` across all 3.1M rows, carries no value.
7. **Resolve product\_id → brand FK** — decide on a strategy (majority vote, hierarchy, manual mapping) for the 6,858 PIDs with conflicting brands before enforcing the foreign key from `products` to `brands`.
