package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.springframework.ai.transformers.TransformersEmbeddingModel;

// Opt in with -Dtest=EnglishRetrievalIT. Uses the real index without writing activity or calling Gemini.
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EnglishRetrievalIT {
    private TransformersEmbeddingModel model;
    private MongoClient mongo;
    private AtlasVectorSearchService search;

    @BeforeAll
    void connect() throws Exception {
        String uri = System.getenv("MONGODB_ATLAS_URI");
        if (uri == null || uri.isBlank()) throw new IllegalStateException("Set MONGODB_ATLAS_URI first");
        var env = System.getenv();
        model = CachedModel.open();
        mongo = MongoClients.create(uri);
        search = new AtlasVectorSearchService(mongo, model,
                env.getOrDefault("MONGODB_DATABASE", "agroassist"),
                env.getOrDefault("MONGODB_COLLECTION", "rag_chunks"),
                env.getOrDefault("MONGODB_VECTOR_INDEX", "agroassist_vector_index"), 5, 384);
    }

    @AfterAll
    void disconnect() throws Exception {
        if (mongo != null) mongo.close();
        if (model != null) model.close();
    }

    @ParameterizedTest
    @CsvFileSource(resources = "/english-retrieval.csv", numLinesToSkip = 1)
    void retrievesExpectedPageOrAbstains(String question, String crop, String stage, String season,
            String district, String expectedSource, Integer expectedPage) {
        var request = new AdvisoryRequest(question, "en", new AdvisoryContext(crop, stage, season, district));
        var results = search.search(request);
        if (expectedSource == null) {
            assertTrue(results.isEmpty());
            return;
        }
        var citations = results.stream().map(RetrievedChunk::citation).toList();
        assertTrue(citations.stream().anyMatch(c -> expectedSource.equals(c.sourceId())
                && expectedPage.equals(c.page())), "Expected source and PDF page in top five");
        assertTrue(citations.stream().filter(c -> c.summary())
                .allMatch(c -> c.url() != null && c.url().endsWith("#page=" + c.page())));
        if (expectedSource.equals("icar-kharif-2025-maharashtra")) {
            assertFalse(citations.stream().anyMatch(c -> c.sourceId().equals("crida-raigad-contingency")));
        }
    }
}
