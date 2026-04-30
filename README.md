# csv-product-data-loader

A Java ETL pipeline that reads a 3.1M-row product catalog CSV and loads it into PostgreSQL. The pipeline runs two streaming passes over the file, normalises brand names into a canonical set, and attempts to recover missing brand values from sibling rows.

---

## How to Run

### Prerequisites

- Java 21
- Maven 3.x
- Docker
- PostgreSQL

### Database Setup

Create a database and run the schema:

```bash
psql -U your_user -d your_db -f src/main/resources/schema.sql
```

This creates two tables: `brands` and `product_variations`.

### Option A: Build and Run from Source

```bash
mvn package jib:dockerBuild
```

```bash
docker run -e DB_HOST=host.docker.internal -e DB_PORT=5432 -e DB_NAME=your_db -e DB_USER=your_user -e DB_PASSWORD=your_password -v /path/to/csv/folder:/data csv-product-data-loader:latest /data/raw_product_data.csv
```

### Option B: Pull and Run Pre-built Image

```bash
docker pull ghcr.io/johansandqvist/csv-product-data-loader:latest
```

```bash
docker run -e DB_HOST=host.docker.internal -e DB_PORT=5432 -e DB_NAME=your_db -e DB_USER=your_user -e DB_PASSWORD=your_password -v /path/to/csv/folder:/data ghcr.io/johansandqvist/csv-product-data-loader:latest /data/raw_product_data.csv
```

### Environment Variables

| Variable | Required | Description |
| --- | --- | --- |
| `DB_HOST` | Yes | PostgreSQL host (`host.docker.internal` to reach localhost from Docker) |
| `DB_PORT` | Yes | PostgreSQL port (typically `5432`) |
| `DB_NAME` | Yes | Database name |
| `DB_USER` | Yes | Database user |
| `DB_PASSWORD` | No | Database password (omit or leave blank for passwordless setups) |

The CSV file path is passed as a command-line argument (shown as `/data/raw_product_data.csv` above).

Example: 
```javascript
docker run -e DB_HOST=host.docker.internal -e DB_PORT=5432 -e DB_NAME=etl_assignment -e DB_USER=user1 -e DB_PASSWORD= -v /Users/johan/Dev/GitHub/csv-product-data-loader:/data csv-product-data-loader:latest /data/raw_product_data.csv
```

---

## My Approach

The approach started with manual data analysis. Before writing any code, the CSV was imported into a local Postgres staging table and explored with SQL queries. An initial schema of three tables — `brands` → `products` → `product_variations` — seemed like a natural fit. During exploration it became clear that many rows contained content in languages I don't understand, and that the same `variant_id` and `product_id` appeared across large numbers of rows. This turned out to be multi-locale duplication — the same product variant repeated multiple times — which changed my loading strategy significantly and led to the two-table schema I ended up with.

Following the manual exploration, Claude (Opus 4.6) was asked to perform a deeper data analysis with context provided (see `AI-Usage.md`). This shed considerable light on the state and structure of the data and informed my plan of reasonable actions taken in the pipeline.
The AI analysis was validate by executing queries to validate its findings.

I then refined my problem statement to: Solve the canonical brands requirement as best as possible with reasonable complexity given allotted time, and make sure all data is loaded with a lossless outcome but fill in blanks where safe to do so with little risk of assigning wrong values to blanks.

The outcome isn't perfect but I do believe you won't get a lot further in a clean list of canonical brands without the use of manual or LLM-based processing. The use of overrides can further address any remaining brands that should be merged.

I first considered a single-pass solution where the brands table held both the canonical value and a normalisation key (lowercased, diacritics stripped, separators and spaces collapsed). For each row read from the CSV, the brand would be normalised and an insert attempted — using a UNIQUE constraint on the normalisation key, only one variant per group could exist, and a duplicate key failure would be handled as a controlled and expected Exception in procesing. This would however leave the first occurrence of a brand as the canonical version regardless of frequency. I abandoned this in favour of a two-pass solution: Pass 1 streams all brand strings into memory, groups them using a normalisation algorithm, and picks the highest-frequency variant per group as canonical. Pass 2 then streams all rows and inserts them with the resolved canonical brand.

A third step was later added to recover missing brand values by looking up sibling rows with the same `variant_id` or `product_id`.

---

## Assumptions

**All locales are kept.** The CSV contains the same product variant repeated across up to 31 language locales. Rather than picking a canonical locale, all rows are loaded as-is into `product_variations`. The `variant_id` column is therefore not unique. This satisfies the lossless requirement. Logic to select a canonical locale would require much more complexity in the process and the ability to translate and understand different languages.

**Brand normalisation picks the highest-frequency variant.** Raw brand strings are grouped by a normalisation key (lowercased, diacritics stripped, separators and spaces collapsed) and the most frequently occurring variant within each group is chosen as the canonical form. For example, `ACNE STUDIOS` (3,589 rows) is resolved to `Acne Studios` (91,303 rows).

**Mojibake and corrupt brand strings are preserved but not linked.** Brand values consisting entirely of `?` or `#` characters are stored verbatim in `brand_raw` but the `brand` FK is set to NULL, keeping the raw data intact without polluting the canonical brand set.

**Missing brands are recovered from sibling rows.** After the initial load, a post-load SQL step fills NULL brand values by finding a non-null brand from rows sharing the same `variant_id` (same product, different locale), falling back to `product_id` (different variant of the same product). Recovered rows are marked in `brand_raw` so the source of the value is visible.

---

## Tradeoffs

**The pipeline is not idempotent.** Running it twice against the same database will insert duplicate rows into `product_variations`, as there is no unique constraint on that table. The `brands` table is safe to re-insert into (`ON CONFLICT DO NOTHING`), but `product_variations` is not. To rerun cleanly, truncate both tables first:

```sql
TRUNCATE product_variations, brands;
```

**Partial failure leaves the database in an inconsistent state.** There is no transaction wrapping the full load. If the pipeline fails mid-way through Pass 2, the rows inserted up to that point will remain in the database. There is no resume or checkpoint mechanism — a failed run should be followed by a truncate and full rerun. Spring Batch was considered as it would have provided built-in support for restartable jobs, step-level checkpointing, and skip/retry policies, but was ruled out to keep the implementation simple for a one-shot load.

**The pipeline is intentionally single-threaded with a single database connection.** The full load completes in approximately 4 minutes on my MacBook Pro with a local database, which was considered acceptable for a one-shot operation. It will be slower when running against a remote database. Pass 2 could be parallelised using multiple threads and a connection pool to reduce that time, but the added complexity was not warranted here.

**Schema design could be improved.** Columns with a small, fixed set of values — `gender`, `age_group`, and `size_type` — are good candidates for Postgres `ENUM` types or lookup tables, which would enforce data integrity at the database level and reduce storage. This was not pursued here in the interest of keeping the schema simple for a one-shot load. `product_name` and `brand_raw` are nullable because the source CSV contains rows where these values are blank — `product_name` has 4 null rows in the dataset, and `brand_raw` is null when the brand column in the CSV is blank. The 4 null `product_name` values are recoverable from sibling locale rows (both belong to Alexander McQueen products), but this was noticed late and extending the brand recovery logic to also cover `product_name` was left out as a known improvement.
There are also extreme outliers in `product_name` that causes that column to be `VARCHAR(512)` but that was intentional in this case deciding not to truncate any data and have a lossless outcome.

**Fuzzy matching was considered but rejected.** Edit-distance matching was evaluated as a way to automatically catch typos in brands like `AG Jeans` vs `AG Jenas`. However, the dataset contains genuinely distinct brands that differ by only 1–2 characters — for example `Alyki` and `Alysi` — which would be incorrectly merged by any fuzzy matching threshold low enough to catch typos. A manual override file was used instead, where each correction is an explicit and confirmed decision.



---

## Efficiency

The CSV is streamed and never loaded into memory in full. Rows are read sequentially and accumulated into batches of 1,000. Each batch is flushed to the database as a single `batchUpdate` call, sending all 1,000 rows in one round trip rather than one insert per row. This keeps both the memory footprint and the number of database round trips bounded regardless of file size.

Pass 1 is read-only and builds only a brand frequency map in memory — a small structure relative to the full dataset. Pass 2 streams the file again and holds at most 1,000 rows in memory at any point.

A multi-threaded implementation of Pass 2 — where multiple threads each consume batches from the CSV and insert concurrently using a connection pool — could significantly reduce the total load time, but was not implemented here in the interest of keeping the pipeline simple.

---

## Additional Reflections

**LLM-based pre-processing could significantly improve data quality.** The dataset contains data quality issues that are straightforward for a language model to detect and resolve but are complex or impossible to handle algorithmically. A good example is corrupted `product_name` values where marketing descriptions have been spliced into the name field with truncation artifacts — e.g. `skull pulloIncorporate Alexander McQueen's signature skull motif into everyday looks...ver`, a corrupted concatenation of `pullover` with a description inserted mid-word. Claude Opus 4.6 identified this class of issue during data analysis. An LLM is also well suited to resolving brand name ambiguity, normalising multi-language content, and detecting encoding corruption across the range of languages present in this dataset. Similar issues exist in `product_type`, where color descriptions or fabric information are mixed into what should be a clean taxonomy hierarchy (e.g. `Clothing > Shirts > TROPICAL GREEN/MIDNIGHT JUNGLE/WHITE`). A pre-processing step that uses an LLM to clean and enrich the CSV, with a review/diff stage before loading, could be a worthwhile investment depending on the intended use case for the loaded data.

I initially thought the brand "404 NOT FOUND |" was a data export artifact that needed to be handled. Little did I know it is a Russian clothing brand. Luckily Gemini corrected me.

## Hands-on vs AI work

I loaded the cvs raw into a table using datatypes and sizes from AI analysis and did manual verification using SQL queries. Counts, Groupings, Ordering etc to validate what was in the analysis report.

I reviewed code output continuously during the session with Claude Code. Sonnet 4.6 produced well structured and readable code. I only made minor modifications on package naming and some variable naming.

The only real issues Claude Code didnt handle well was how to facilitate curly apostrophe normalisation in brands and encoding strings in the brand-overrides.properties file and required me to iterated with it and do some debugging in IntelliJ so prompt correctly.
In general, implementing the `BrandNormalizer` class required several rounds of refining prompts and validating output and running tests to get it where I wanted it.

Copilot code review was not very impressive and lacked from not having enough context. It was more of a interest from me to see what it did output. It did have a couple of valid points that I decided to act on and implement but it would have been much better to have used another Claude session with context and 

I ran unit tests, created and truncated the database table manually during iterations of development and testing.