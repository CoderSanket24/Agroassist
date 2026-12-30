package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.springframework.ai.transformers.TransformersEmbeddingModel;
import org.springframework.core.io.FileSystemResource;

// Opt in with -Dtest=EnglishRetrievalIT. Uses the real index without writing activity or calling Gemini.
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EnglishRetrievalIT {
    private final TransformersEmbeddingModel model = new TransformersEmbeddingModel();
    private MongoClient mongo;
    private AtlasVectorSearchService search;

    @BeforeAll
    void connect() throws Exception {
        String uri = System.getenv("MONGODB_ATLAS_URI");
        if (uri == null || uri.isBlank()) throw new IllegalStateException("Set MONGODB_ATLAS_URI first");
        var env = System.getenv();
        var cache = Path.of(env.getOrDefault("RAG_MODEL_CACHE_DIR", "./.cache/agroassist-embedding-model"));
        model.setModelResource(cachedFile(cache, "model.onnx"));
        model.setTokenizerResource(cachedFile(cache, "tokenizer.json"));
        model.setDisableCaching(true);
        model.afterPropertiesSet();
        mongo = MongoClients.create(uri);
        search = new AtlasVectorSearchService(mongo, model,
                env.getOrDefault("MONGODB_DATABASE", "agroassist"),
                env.getOrDefault("MONGODB_COLLECTION", "rag_chunks"),
                env.getOrDefault("MONGODB_VECTOR_INDEX", "agroassist_vector_index"), 5, 384);
    }

    private FileSystemResource cachedFile(Path cache, String name) throws IOException {
        try (var files = Files.walk(cache)) {
            var matches = files.filter(path -> path.getFileName().toString().equals(name)).toList();
            if (matches.size() != 1) throw new IOException("Expected exactly one " + name + " in " + cache);
            return new FileSystemResource(matches.getFirst());
        }
    }

    @AfterAll
    void disconnect() throws Exception {
        if (mongo != null) mongo.close();
        model.close();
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
