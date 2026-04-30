package com.etl.assignment.pipeline;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;

public class BrandNormalizer {

    private static final Logger log = LoggerFactory.getLogger(BrandNormalizer.class);

    private final Map<String, String> overrides;

    public BrandNormalizer() {
        this.overrides = loadOverrides();
    }

    BrandNormalizer(Map<String, String> overrides) {
        this.overrides = Map.copyOf(overrides);
    }

    /**
     * Builds a map of stripped-raw-brand → canonical-brand-string.
     *
     * Manual overrides are applied first, then grouping key normalization.
     * Canonical string: the stripped (or overridden) value with the highest row frequency in the group.
     */
    public Map<String, String> buildCanonicalMap(Map<String, Integer> brandFrequencies) {
        Map<String, Map<String, Integer>> groups = new HashMap<>();
        int overrideCount = 0;

        for (Map.Entry<String, Integer> entry : brandFrequencies.entrySet()) {
            String raw = entry.getKey();
            if (raw == null || isMojibake(raw)) continue;

            String stripped = raw.strip();
            if (stripped.isEmpty()) continue;

            String resolved = overrides.getOrDefault(stripped, stripped);
            if (!resolved.equals(stripped)) {
                log.info("Override applied: '{}' -> '{}'", stripped, resolved);
                overrideCount++;
            }

            String key = groupingKey(resolved);
            if (key.isBlank()) continue;

            groups.computeIfAbsent(key, k -> new HashMap<>())
                  .merge(resolved, entry.getValue(), Integer::sum);
        }

        Map<String, String> canonicalMap = new HashMap<>();
        for (Map.Entry<String, Map<String, Integer>> group : groups.entrySet()) {
            String canonical = group.getValue().entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .map(Map.Entry::getKey)
                    .orElseThrow();

            for (String resolved : group.getValue().keySet()) {
                canonicalMap.put(resolved, canonical);
            }
        }

        int canonicalCount = new HashSet<>(canonicalMap.values()).size();
        log.info("Brand normalization complete: {} raw strings resolved to {} canonical brands, {} manual overrides applied",
                canonicalMap.size(), canonicalCount, overrideCount);

        return canonicalMap;
    }

    /**
     * Resolves a raw brand value from the CSV to its canonical form.
     * Returns null if the value is null, blank, or mojibake.
     */
    public String resolve(String brandRaw, Map<String, String> canonicalMap) {
        if (brandRaw == null) return null;
        if (isMojibake(brandRaw)) return null;
        String stripped = brandRaw.strip();
        if (stripped.isEmpty()) return null;
        String resolved = overrides.getOrDefault(stripped, stripped);
        return canonicalMap.get(resolved);
    }

    // Used only for grouping — never stored
    String groupingKey(String raw) {
        return Normalizer.normalize(raw.strip(), Normalizer.Form.NFD)
                .replaceAll("\\p{Mn}", "")    // strip diacritics: é→e, í→i, á→a
                .replace('\u2019', '\'')  // curly apostrophe \u2192 straight apostrophe
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s*&\\s*", "&")
                .replaceAll("\\s*\\+\\s*", "+")
                .replaceAll("\\s*\\.\\s*", ".")
                .replaceAll("\\s*-\\s*", "")  // remove hyphen: "Alled-Martinez" → "alledmartinez"
                .replaceAll("\\s*_\\s*", "_")
                .replaceAll("\\s*\\|\\s*", "")
                .replaceAll("\\s+", "");
    }

    boolean isMojibake(String raw) {
        if (raw == null) return false;
        String stripped = raw.strip();
        return !stripped.isEmpty() && stripped.chars().allMatch(c -> c == '?' || c == '#' || Character.isWhitespace(c));
    }

    private Map<String, String> loadOverrides() {
        try (InputStream is = getClass().getResourceAsStream("/brand-overrides.properties")) {
            if (is == null) {
                log.warn("brand-overrides.properties not found on classpath");
                return Map.of();
            }
            Map<String, String> map = new HashMap<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.strip();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    int sep = line.indexOf('=');
                    if (sep < 1) continue;
                    String key   = line.substring(0, sep).strip();
                    String value = line.substring(sep + 1).strip();
                    if (!key.isEmpty() && !value.isEmpty()) {
                        map.put(key, value);
                    }
                }
            }
            log.info("Loaded {} brand overrides", map.size());
            return map;
        } catch (IOException e) {
            log.error("Failed to load brand-overrides.properties", e);
            return Map.of();
        }
    }
}
