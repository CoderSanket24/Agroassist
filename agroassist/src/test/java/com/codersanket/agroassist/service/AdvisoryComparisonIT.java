package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Explicit, local benchmark. No public endpoint, farmer account or activity writes. */
class AdvisoryComparisonIT {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String BASELINE = """
            You are a careful agricultural information assistant. Answer from your own knowledge.
            Do not invent source names, facts, pesticides, dosages, or citations.
            If you cannot answer safely, say so and set needsMoreContext to true.
            Use local guidance only for the place, season and growth stage it describes.
            Name that scope when it matters. Ask a focused follow-up if information is missing.
            A historical trial is an example, not a current prescription.
            Do not turn a lab experiment or general prevention advice into a field treatment.
            Give short, practical steps in plain text without Markdown. Explain your reasoning and
            limitations. Leave citedChunkIds empty. Return only fields matching the required JSON schema.
            """;

    static String baselinePrompt(AdvisoryRequest request) {
        String language = switch (request.language()) {
            case "hi" -> "Hindi using Devanagari";
            case "mr" -> "Marathi using Devanagari";
            default -> "English";
        };
        return "Write answer and whyThisAdvice in " + language + ".\nFarmer question:\n" + request.question()
                + "\n\nFarmer context (may be empty):\n"
                + JSON.writeValueAsString(AdvisoryService.toContextMap(request.context()));
    }

    static AdvisoryRequest request(JsonNode item) {
        return new AdvisoryRequest(item.path("question").asString(), item.path("language").asString("en"),
                JSON.treeToValue(item.path("context"), AdvisoryContext.class));
    }

    @Test
    void compare() throws Exception {
        var env = System.getenv();
        String run = env.get("AGROASSIST_EVAL_RUN");
        if (run == null || !run.matches("[a-zA-Z0-9_-]{1,50}")) {
            throw new IllegalStateException("Use evaluation/evaluate.py run with a run name");
        }
        Path root = Path.of("../evaluation/runs", run);
        var settings = JSON.readTree(root.resolve("settings.json").toFile());
        var cases = JSON.readTree(root.resolve("cases.json").toFile());
        var provider = AdvisoryModelConfig.Provider.valueOf(
                settings.path("provider").asString().toUpperCase(Locale.ROOT));
        String apiKey = env.get(provider + "_API_KEY");
        if (apiKey == null || apiKey.isBlank()) throw new IllegalStateException("Missing API key for " + provider);
        boolean groq = provider == AdvisoryModelConfig.Provider.GROQ;
        var transport = AdvisoryModelConfig.model(provider, settings.path("model").asString(), apiKey,
                groq ? "https://api.groq.com/openai/v1" : "https://generativelanguage.googleapis.com/v1beta/models",
                Duration.ofSeconds(15), Duration.ofSeconds(90));
        // A benchmark must never substitute a different provider on failures.
        var client = new AdvisoryAnswerClient(JSON, transport, null);
        try (var model = CachedModel.open()) {
            var search = new PublicSummarySearch(model, settings.path("topK").asInt());
            double minimum = settings.path("minimumScore").asDouble();
            var advisory = new AdvisoryService(search, client, minimum);
            int index = 0;
            for (var item : cases) {
                String id = item.path("id").asString();
                if (!id.matches("[a-z0-9-]+")) throw new IllegalArgumentException("Invalid case ID");
                var input = request(item);
                // Alternate order so a provider outage does not always hit the same mode first.
                var modes = (index++ % 2 == 0) ? List.of("llm", "rag") : List.of("rag", "llm");
                for (String mode : modes) {
                    Path file = root.resolve(id + "." + mode + ".json");
                    if (Files.exists(file) && JSON.readTree(file.toFile()).has("answer")) continue;
                    var output = new LinkedHashMap<String, Object>();
                    output.put("id", id);
                    output.put("mode", mode);
                    long start = System.nanoTime();
                    try {
                        if (mode.equals("llm")) {
                            var result = client.requestAdvisory(BASELINE, baselinePrompt(input));
                            output.put("answer", result.answer());
                            output.put("why", result.whyThisAdvice());
                            output.put("needsMoreContext", result.needsMoreContext());
                            output.put("citations", List.of());
                        } else {
                            // Capture the winning search once, independently of the model's citation decision.
                            var hits = advisory.retrieve(input);
                            output.put("retrieved", hits.stream()
                                    .map(c -> new Reference(c.citation().sourceId(), c.citation().page())).toList());
                            var result = advisory.evaluate(input, hits);
                            output.put("answer", result.answer());
                            output.put("why", result.whyThisAdvice());
                            output.put("needsMoreContext", result.needsMoreContext());
                            output.put("score", result.confidence().score());
                            output.put("citations", result.citations().stream()
                                    .map(c -> new Reference(c.sourceId(), c.page())).toList());
                        }
                    } catch (ResponseStatusException failure) {
                        // Logs, response bodies and provider URLs can contain sensitive details.
                        String error = failure.getCause() instanceof RestClientResponseException cause
                                ? provider + " HTTP " + cause.getStatusCode().value()
                                : "Advisory HTTP " + failure.getStatusCode().value();
                        output.put("error", error);
                    }
                    output.put("elapsedMs", Duration.ofNanos(System.nanoTime() - start).toMillis());
                    Path temp = file.resolveSibling(file.getFileName() + ".tmp");
                    JSON.writeValue(temp.toFile(), output);
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    System.out.println("Comparison " + id + " " + mode + " " + output.getOrDefault("error", "OK"));
                    if (List.of(429, 401, 403, 400, 404).stream()
                            .anyMatch(code -> (provider + " HTTP " + code).equals(output.get("error")))) {
                        throw new IllegalStateException("Provider quota or authentication error. Resume this run later.");
                    }
                    Thread.sleep(groq ? 12000 : 4000);
                }
            }
        }
    }

    private record Reference(String sourceId, Integer page) {}
}
