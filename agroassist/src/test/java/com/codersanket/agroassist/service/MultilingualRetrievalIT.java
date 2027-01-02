package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codersanket.agroassist.dto.AdvisoryCitation;
import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.mongodb.client.MongoClients;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Paired retrieval checks. An unsupported question can still have a related passage. */
class MultilingualRetrievalIT {
    @Test
    void checkContextSetAfterTopicSelection() throws Exception {
        var json = new ObjectMapper();
        var rows = json.readTree(Path.of("../evaluation/context-cases.json").toFile());
        try (var model = CachedModel.open()) {
            var service = new AdvisoryService(new PublicSummarySearch(model, 5), null, 0.45);
            for (String variant : List.of("en", "hi", "mr", "mixed", "roman")) {
                for (var row : rows) {
                    var data = row.get(variant);
                    var context = new AdvisoryContext(data.get(1).asString(), data.get(2).asString(),
                            data.get(3).asString(), data.get(4).asString());
                    var language = List.of("en", "hi").contains(variant) ? variant : "mr";
                    var hits = service.retrieve(new AdvisoryRequest(data.get(0).asString(), language, context));
                    String key = variant + " " + row.get("id").asString();
                    if (row.get("answerable").asBoolean()) {
                        assertFalse(hits.isEmpty(), key);
                        assertTrue(matches(row, hits.getFirst().citation()), key);
                    } else {
                        assertTrue(hits.isEmpty(), key);
                    }
                }
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AGROASSIST_MULTILINGUAL_ATLAS", matches = "true")
    void checkLiveIndexWithoutCallingGeneration() throws Exception {
        var env = System.getenv();
        try (var model = CachedModel.open(); var mongo = MongoClients.create(env.get("MONGODB_ATLAS_URI"))) {
            var search = new AtlasVectorSearchService(mongo, model,
                    env.getOrDefault("MONGODB_DATABASE", "agroassist"),
                    env.getOrDefault("MONGODB_COLLECTION", "rag_chunks"),
                    env.getOrDefault("MONGODB_VECTOR_INDEX", "agroassist_vector_index"), 5, 384);
            var json = new ObjectMapper();
            var root = Path.of("../evaluation");
            var service = new AdvisoryService(search, null, 0.45);
            for (var question : List.of(
                    new AdvisoryRequest("गेहूँ की खेती कब शुरू कर सकते हैं?", "hi", null),
                    new AdvisoryRequest("गव्हाची पेरणी कधी करावी?", "mr", null),
                    new AdvisoryRequest("When can I start farming wheat?", "en", null))) {
                var matches = service.retrieve(question);
                System.out.printf("ATLAS wheat %s eligible=%d%n", question.language(), matches.size());
                assertTrue(matches.stream().noneMatch(hit -> hit.topics().contains("plant-pathology")
                        && !hit.topics().contains("sowing") && !hit.topics().contains("planting")));
            }
            var cases = json.readTree(root.resolve("cases.json").toFile());
            var translations = json.readTree(root.resolve("multilingual-cases.json").toFile());
            for (String variant : List.of("hi", "mr", "mixed", "roman")) {
                int total = 0, hits = 0;
                for (int i = 0; i < cases.size(); i++) {
                    var row = cases.get(i);
                    if (!row.get("answerable").asBoolean()) continue;
                    var input = translations.get(i).get(variant);
                    var request = new AdvisoryRequest(input.get("question").asString(), variant.equals("hi") ? "hi" : "mr",
                            json.treeToValue(input.get("context"), AdvisoryContext.class));
                    var results = service.retrieve(request);
                    total++;
                    if (results.stream().anyMatch(r -> r.score() >= 0.45 && matches(row, r.citation()))) hits++;
                    else System.out.printf("ATLAS miss %s %s%n", variant, row.get("id").asString());
                }
                System.out.printf("ATLAS %s top5=%d/%d%n", variant, hits, total);
                assertEquals(total, hits, variant);
            }
        }
    }

    private static boolean matches(JsonNode row, AdvisoryCitation citation) {
        return row.get("source").asString().equals(citation.sourceId())
                && Integer.valueOf(row.get("page").asInt()).equals(citation.page());
    }

    @Test
    void compareSameQuestionsAndSourcePages() throws Exception {
        var json = new ObjectMapper();
        var root = Path.of("../evaluation");
        var cases = json.readTree(root.resolve("cases.json").toFile());
        var translations = json.readTree(root.resolve("multilingual-cases.json").toFile());
        assertEquals(cases.size(), translations.size());
        try (var model = CachedModel.open()) {
            var search = new PublicSummarySearch(model, 5);
            for (String variant : List.of("en", "hi", "mr", "mixed", "roman")) {
                for (boolean hybrid : List.of(false, true)) {
                    int total = 0, first = 0, hits = 0, empty = 0, unsupported = 0, queries = 0;
                    double reciprocal = 0;
                    for (int i = 0; i < cases.size(); i++) {
                        var row = cases.get(i);
                        assertEquals(row.get("id"), translations.get(i).get("id"));
                        var input = variant.equals("en") ? row : translations.get(i).get(variant);
                        var context = json.treeToValue(input.get("context"), AdvisoryContext.class);
                        String language = variant.equals("en") || variant.equals("hi") ? variant : "mr";
                        var request = new AdvisoryRequest(input.get("question").asString(), language, context);
                        var calls = new java.util.ArrayList<AdvisoryRequest>();
                        AdvisorySearch counted = q -> {
                            calls.add(q);
                            return search.search(q);
                        };
                        var results = hybrid ? MultilingualQueries.retrieve(request, counted, 0.45) : counted.search(request);
                        queries += calls.size();
                        var relevant = results.stream().filter(r -> r.score() >= 0.45).toList();
                        if (!row.get("answerable").asBoolean()) {
                            unsupported++;
                            if (relevant.isEmpty()) empty++;
                            if (row.get("id").asString().equals("missing-reading")) assertTrue(relevant.isEmpty());
                            continue;
                        }
                        total++;
                        for (int rank = 1; rank <= relevant.size(); rank++) {
                            var citation = relevant.get(rank - 1).citation();
                            if (matches(row, citation)) {
                                if (rank == 1) first++;
                                hits++;
                                reciprocal += 1.0 / rank;
                                break;
                            }
                        }
                    }
                    System.out.printf(Locale.ROOT, "LANG %s %s top1=%d/%d top5=%d/%d MRR=%.3f emptyUnsupported=%d/%d queries=%d%n",
                            variant, hybrid ? "hybrid" : "direct", first, total, hits, total, reciprocal / total,
                            empty, unsupported, queries);
                    if (hybrid) assertEquals(total, hits, variant);
                }
            }
        }
    }
}
