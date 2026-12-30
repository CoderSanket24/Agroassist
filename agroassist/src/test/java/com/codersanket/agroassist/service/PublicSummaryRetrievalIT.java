package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.ai.transformers.TransformersEmbeddingModel;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// Uses the cached model without Gemini, Atlas, or a database.
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PublicSummaryRetrievalIT {
    private TransformersEmbeddingModel model;
    private PublicSummarySearch search;

    @BeforeAll
    void connect() throws Exception {
        model = CachedModel.open();
        search = new PublicSummarySearch(model, 5);
    }

    @AfterAll
    void close() throws Exception {
        if (model != null) model.close();
    }

    static Iterable<JsonNode> cases() {
        return new ObjectMapper().readTree(Path.of("../evaluation/cases.json").toFile()).values();
    }

    @ParameterizedTest(name = "Public summary retrieval {index}")
    @MethodSource("cases")
    void matchesReferenceOrFindsNoCandidate(JsonNode item) {
        var results = search.search(AdvisoryComparisonIT.request(item)).stream()
                .filter(chunk -> chunk.score() >= 0.45).toList();
        if (item.path("source").isNull()) {
            assertTrue(results.isEmpty(), item.path("id").asString());
            return;
        }
        assertTrue(results.stream().anyMatch(chunk ->
                item.path("source").asString().equals(chunk.citation().sourceId())
                        && chunk.citation().page() == item.path("page").asInt()), item.path("id").asString());
    }
}
