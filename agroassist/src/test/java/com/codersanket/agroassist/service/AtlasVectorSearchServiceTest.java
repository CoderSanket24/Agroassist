package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.mongodb.client.MongoClient;
import java.util.List;
import org.bson.Document;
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
                () -> service.search(new AdvisoryRequest("tomato leaf spots", "en", null)));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    void reportsEmbeddingModelFailuresAsServiceUnavailable() {
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        when(embeddingModel.embed("tomato leaf spots")).thenThrow(new IllegalStateException("model unavailable"));
        AtlasVectorSearchService service = service(mock(MongoClient.class), embeddingModel);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.search(new AdvisoryRequest("leaf spots", "en",
                        new AdvisoryContext("tomato", null, null, null))));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    void excludesMismatchedDistrictsAndSeasonsWithoutLosingGeneralEvidence() {
        var local = new Document("districts", List.of("raigad", "thane")).append("season", "kharif");
        var farmer = new AdvisoryContext("rice", "nursery", " Rainy ", " Raigad ");
        assertTrue(AtlasVectorSearchService.matchesContext(local, farmer));
        assertTrue(AtlasVectorSearchService.matchesContext(new Document(), farmer));
        assertFalse(AtlasVectorSearchService.matchesContext(local,
                new AdvisoryContext("rice", null, "monsoon", "Pune")));
        assertFalse(AtlasVectorSearchService.matchesContext(local,
                new AdvisoryContext("rice", null, "rabi", "Raigad")));
    }

    @Test
    void recognizesCommonCropNames() {
        assertEquals("rice", AtlasVectorSearchService.normalizeCrop(" Paddy "));
        assertEquals("maize", AtlasVectorSearchService.normalizeCrop("corn"));
        assertEquals("tomato", AtlasVectorSearchService.normalizeCrop("Tomato"));
    }

    @Test
    void removesRepeatedPdfHeadersWithoutLosingTheFirstSentence() {
        assertEquals("Rice symptoms", AtlasVectorSearchService.cleanPassage(
                "10 | P r a c t i c a l  m a n u a l\n c r o p s  - I\n Rice   symptoms"));
        assertEquals("4. Crop management", AtlasVectorSearchService.cleanPassage(
                "Bhumi Publishing, India \n30 \n4. Crop management"));
        assertEquals("30 days after sowing", AtlasVectorSearchService.cleanPassage("30 days after sowing"));
    }

    private static AtlasVectorSearchService service(MongoClient mongoClient, EmbeddingModel embeddingModel) {
        return new AtlasVectorSearchService(
                mongoClient, embeddingModel, "agroassist", "rag_chunks", "agroassist_vector_index", 5, 384);
    }
}
