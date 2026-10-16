package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mongodb.client.MongoClient;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class AtlasVectorSearchServiceTest {

    @Test
    void rejectsEmbeddingsWithDimensionsThatDoNotMatchTheAtlasIndex() {
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        when(embeddingModel.embed("tomato leaf spots")).thenReturn(new float[] {0.1f, 0.2f});
        AtlasVectorSearchService service = service(null, embeddingModel);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.search("tomato leaf spots", null));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    void reportsEmbeddingModelFailuresAsServiceUnavailable() {
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        when(embeddingModel.embed("tomato leaf spots")).thenThrow(new IllegalStateException("model unavailable"));
        AtlasVectorSearchService service = service(mock(MongoClient.class), embeddingModel);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.search("tomato leaf spots", "tomato"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    private static AtlasVectorSearchService service(MongoClient mongoClient, EmbeddingModel embeddingModel) {
        return new AtlasVectorSearchService(
                mongoClient, embeddingModel, "agroassist", "rag_chunks", "agroassist_vector_index", 5, 384);
    }
}
