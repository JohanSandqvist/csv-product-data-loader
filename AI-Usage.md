# AI-Usage

## Summary

AI-enabled workflow from analysis to implementation and documentation.

- **Claude Desktop (Opus 4.6)** was used for data analysis as I prefer it's UI for consuming long analysis reports. At the end of the analysis session, I asked it to summarise to a report found in the repo called `Opus 4.6 - Data Analysis.md`
- **Claude Code CLI (Sonnet 4.6)** was used to initialise the project, bootstrap the application, write all production code and unit tests, and assist with documentation.
- **Copilot plugin within IntelliJ** (Claude Haiku 4.5) was used to perform some code review pass.es
- **Gemini** was used to investigate som brands and among other things, corrected me on the brand "404 NOT FOUND |" — I had assumed it was a data export artifact, but it is in fact a Russian clothing brand.
- **ChatGPT** was use in a few cases when I was stuck on some SQL query issue in analysis and mainly because of old muscle memory. Cloud have stayed in Claude and benefited from same context.

---

## Data Analysis (Opus 4.6)

Claude Opus 4.6 was given the raw CSV file along with context about the assignment requirements and asked to perform a thorough data analysis. The full output is in `Opus 4.6 - Data Analysis.md`.

Key findings that directly shaped the implementation:

- **Multi-locale duplication** — the same `variant_id` appears up to 31 times with translated field values. This ruled out a three-table schema and led to the two-table design where all locale rows are kept.
- **Brand name variants** — 943 distinct raw brand strings reducing to ~731 case-insensitive groups, with further grouping possible through diacritic normalisation and separator handling.
- **Mojibake** — a subset of brand strings consisting entirely of `?` characters, identified as encoding corruption.
- **`size_type`**** is constant** — `regular` across all 3.1M rows, initially flagged as a candidate for exclusion (later reversed to satisfy lossless requirement).
- **Missing brands** — 3,423 rows with null brand, of which a subset are recoverable from sibling rows.
- **`product_name`**** data quality issues** — corrupted values with marketing descriptions spliced in mid-word, identified as a class of issue that is difficult to resolve algorithmically.

The analysis findings were validated by running SQL queries against a local staging table before any pipeline code was written.

###  Critiques 
Opus did a great job I think but it did miss some cases and outliers in the product_name column that I had to specifically prompt it to look into. 
---

## Implementation (Sonnet 4.6)

The full implementation was produced in a Claude Code CLI session. Below are the key prompts that drove the major design decisions.

**Technology stack**
> *"I want to use Java and Spring but not SpringBoot. The project will read a CSV file using Apache Commons CSV and use Spring JdbcTemplate to write to a Postgres database."*
> *"I want to use Maven and I want Maven to also build a Docker image and to run it I want to pass env variables containing the database access config parameters and the CSV file name as command line arguments."*

This set the foundation: Java 21, Spring Framework (manual bean wiring, no component scanning), Commons CSV for streaming, JdbcTemplate with `SingleConnectionDataSource`, Maven with Jib for Docker.

**Schema and pipeline design**
> *"I want to revisit the database schema. I'm thinking to only have 2 tables: brands and product\_variations. product\_variations should have an added column called brand\_raw with the untouched brand value from the CSV and brand should be FK to the canonical brands table."*
> *"The brands table should still build a canonical set of brands using the strip whitespace → group case-insensitively → pick highest-frequency variant logic."*

This established the two-pass pipeline: Pass 1 collects brand frequencies, brand normalisation picks the canonical form per group, Pass 2 streams and inserts all rows with the resolved FK.

**Brand normalisation rules**
A series of prompts refined the grouping key step by step:
> *"One more addition to the grouping logic. Similar to & and + we should treat . - and \_ the same."*
> *"There is also these that fail to be grouped together: Alled Martínez / Alled-Martinez / Au Depart / Au Départ / Aranaz / Aranáz"* — led to NFD diacritic stripping.
> *"16Arlington and 16 ARLINGTON should be the same. We should remove spaces too same way as & or +"*
> *"We should do the same for the | sign as in '404 NOT FOUND |'"*

**Mojibake and corrupt data**
> *"I see one case where '#####' is allowed as brand but I want that to be mapped to null. Any strings containing just a sequence of # characters should be mapped to null."*

Extended the mojibake detection to cover sequences of `#` characters in addition to `?`.

**Manual override map**
> *"Lets go with the manual override map. Anni Lu should be Anni Lui and AG Jenas should be AG Jeans and Amal Ai Raisi should be Amal Al Raisi."*

Introduced `brand-overrides.properties` and a package-private constructor on `BrandNormalizer` to inject overrides in tests without relying on classpath loading.

**Pass 3: brand recovery**
> *"Its probably more of a post-load SQL step. Data analysis showed that some rows are missing brand but using the variant and product ids, its possible to recover that value from other rows. I would like to do that and log how many product\_variation rows had its brand recovered."*
> *"I want the brand\_raw column to be updated to either 'Recovered from variant\_id' or 'Recovered from product\_id' so its visible in the database that the brand value is not from the CSV."*

Led to two SQL `UPDATE ... FROM (SELECT ROW_NUMBER() OVER ...)` statements using window functions to pick the most frequent brand per group.

###  Critiques 
Claude Code with Sonnet 4.6 only made a few things that I had to correct during development. I didnt like the package structure but can't really blame it as it used com.{my name}. and I just didn't like that and wasn't specific about it in my prompts either.

It did mess up making sure the brand-overrides.properties was available during unit tests.
It also had some issues implementing the stripping of diacritics and curly apostrophe in my normalisation algorithm.

Overall, impressed, by the readability and structure of the output.

**Code review items (from Copilot)**
A Copilot code review flagged four items. Two were implemented: CSV header validation at the start of Pass 1, and row number logging on parse errors. Two were rejected as inappropriate for this design: replacing `SingleConnectionDataSource` with HikariCP (unnecessary for a single-threaded pipeline) and prepared statement reuse (negligible gain for a one-shot load).

### Critiques 
This wasn't the best experience but did provide som value but clearly lacked context that could have helped. 50% of the findings I decided not to act on but it did point out some low hanging fruit that was good.
---

## Documentation (Sonnet 4.6)

`CLAUDE.md` was generated using the `/init` slash command in Claude Code, which analysed the codebase and produced project-specific guidance for future sessions covering build commands, architecture, and pipeline behaviour.

`README.md` was written collaboratively — structure and section headings were iterated on through conversation, with content drafted by Claude and refined with manual edits. Key prompts that shaped the document:

> *"I need to have clear and concise sections about the implementation and how to run... But I also need clear sections about My approach to the problem, My Assumptions, Tradeoffs in my implementation."*

> *"I want to add a section at the top called Assignment Assumptions & Approach. I want to cover that this process isn't idempotent on rerun and how it behaves on partial failure mid-load."*

> *"In the README, please add that fuzzy matching was considered but that there are brands that are so similar that it could result in the wrong outcomes."* — refined through follow-up to reflect the actual reasoning: edit-distance matching was evaluated for typos like `AG Jeans` vs `AG Jenas`, but rejected because genuinely distinct brands like `Alyki` and `Alysi` differ by only 1–2 characters.

This document was also written by asking Claude Code to populate the Analysis, Implementation, and Documentation sections based on the full session context and session conversation, then manually reviewed and edited in Nimbalyst to ensure the content accurately reflected the actual workflow and intent.

### Critiques 
Not much really to complain about. It only got some smaller stuff wrong that I needed to correct such as Nimbalyst. It all of sudden decided to mention another editor I had never mentioned or used.
As always, you need to read through and make sure it content you are happy with.