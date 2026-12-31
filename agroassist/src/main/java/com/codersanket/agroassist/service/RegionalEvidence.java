package com.codersanket.agroassist.service;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import tools.jackson.databind.ObjectMapper;

/** Conservative translation check. Matching a number cannot establish that its meaning is correct. */
final class RegionalEvidence {
    private record Translation(String en, String hi, String mr) {}

    private static final Map<String, Translation> TRANSLATIONS = loadTranslations();

    private RegionalEvidence() {}

    // Key by the exact English passage. A changed source must never receive a stale translation.
    private static Map<String, Translation> loadTranslations() {
        try (var stream = RegionalEvidence.class.getResourceAsStream("/summary-translations.json")) {
            var rows = new ObjectMapper().readValue(stream, Translation[].class);
            return java.util.Arrays.stream(rows).collect(Collectors.toUnmodifiableMap(Translation::en, row -> row));
        } catch (IOException e) {
            throw new IllegalStateException("Could not read regional summaries", e);
        }
    }

    static String translation(RetrievedChunk chunk, String language) {
        if (!chunk.citation().summary()) return null;
        var row = TRANSLATIONS.get(chunk.text());
        if (row == null) return null;
        return switch (language) {
            case "hi" -> row.hi();
            case "mr" -> row.mr();
            default -> null;
        };
    }

    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final Pattern DAYS = Pattern.compile("(?:दिन|दिवस)");
    private static final Pattern WEEKS = Pattern.compile("(?:हफ्त|हफ़्त|सप्ताह|आठवड)");
    private static final Pattern SOURCE_DAYS = Pattern.compile("(?i)\\bdays?\\b");
    private static final Pattern SOURCE_WEEKS = Pattern.compile("(?i)\\bweeks?\\b");

    static boolean supportsQuantities(String prose, List<RetrievedChunk> cited) {
        String evidence = cited.stream().map(RetrievedChunk::text).collect(Collectors.joining(" "));
        if (DAYS.matcher(prose).find() && !SOURCE_DAYS.matcher(evidence).find()) return false;
        if (WEEKS.matcher(prose).find() && !SOURCE_WEEKS.matcher(evidence).find()) return false;
        return numbers(evidence).containsAll(numbers(prose));
    }

    private static Set<String> numbers(String text) {
        var normalized = new StringBuilder();
        text.codePoints().forEach(c -> normalized.appendCodePoint(
                Character.isDigit(c) ? '0' + Character.digit(c, 10) : c));
        // Small whole numbers are sometimes written out in English passages.
        String digits = normalized.toString()
                .replaceAll("(?i)\\bfirst\\b", "1")
                .replaceAll("(?i)\\bone\\b", "1").replaceAll("(?i)\\btwo\\b", "2")
                .replaceAll("(?i)\\bthree\\b", "3").replaceAll("(?i)\\bfour\\b", "4");
        return NUMBER.matcher(digits).results().map(MatchResult::group).collect(Collectors.toSet());
    }
}
