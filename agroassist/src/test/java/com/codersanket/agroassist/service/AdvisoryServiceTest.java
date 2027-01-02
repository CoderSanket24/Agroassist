package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.codersanket.agroassist.dto.AdvisoryCitation;
import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.codersanket.agroassist.dto.AdvisoryResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class AdvisoryServiceTest {

    @Test
    void translationsAreBoundToExactSummaryTextAndPreserveTheOriginalQuantities() throws Exception {
        var json = new ObjectMapper();
        int count = 0;
        try (var originals = java.nio.file.Files.list(java.nio.file.Path.of("../knowledge-base/documents"))) {
            for (var file : originals.filter(f -> f.toString().endsWith(".json")).toList()) {
                for (var row : json.readTree(file.toFile())) {
                    String text = row.get("text").asString();
                    var citation = new AdvisoryCitation("id", "guide", "organization", null, 1, text, true);
                    var passage = new RetrievedChunk("key", text, citation, 0.8);
                    for (String code : List.of("hi", "mr")) {
                        String translation = RegionalEvidence.translation(passage, code);
                        assertTrue(translation != null && !translation.isBlank(), text);
                        assertTrue(RegionalEvidence.supportsQuantities(translation, List.of(passage)), text);
                        var changed = new RetrievedChunk("key", text + " changed", citation, 0.8);
                        assertEquals(null, RegionalEvidence.translation(changed, code));
                    }
                    count++;
                }
            }
        }
        assertEquals(16, count);
    }

    @Test
    void transportFailureMayShowOnlyALabelledPublicPassageAndNeverARecommendation() {
        var json = new ObjectMapper();
        String text = "In Konkan, including Raigad, sow the kharif rice nursery when monsoon rains begin, typically in the first two weeks of June.";
        var citation = new AdvisoryCitation("icar", "Rice guide", "ICAR", null, 175, text, true);
        var client = new AdvisoryAnswerClient(json, (instructions, prompt) -> {
            assertTrue(prompt.contains("रोपवाटिकेची पेरणी"));
            throw new org.springframework.web.client.HttpClientErrorException(org.springframework.http.HttpStatus.BAD_REQUEST);
        }, null);
        var question = new AdvisoryRequest("भात nursery sowing?", "mr", null);
        var service = new AdvisoryService(r -> List.of(new RetrievedChunk("id", text, citation, 0.8)), client, 0.45);
        var result = service.answer(question);
        assertTrue(result.needsMoreContext());
        assertTrue(result.sourceOnly());
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.evaluate(question, service.retrieve(question)));
        assertTrue(result.answer().startsWith("फक्त संबंधित स्रोताचा अनुवाद"));
        assertTrue(result.answer().contains("जूनच्या पहिल्या दोन आठवड्यांत"));
        assertEquals(List.of(citation), result.citations());

        var weak = new AdvisoryService(r -> List.of(new RetrievedChunk("id", text, citation, 0.62)), client, 0.45);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> weak.answer(question));
    }

    @Test
    void filtersRegionalQuantitiesAgainstCitedPassagesOnly() {
        var weeks = new RetrievedChunk("a", "Typically in the first two weeks of June.", null, 0.8);
        var days = new RetrievedChunk("b", "Use 21-day seedlings.", null, 0.7);
        assertTrue(RegionalEvidence.supportsQuantities("जूनच्या पहिल्या २ आठवड्यांत", List.of(weeks)));
        assertTrue(RegionalEvidence.supportsQuantities("२१ दिन", List.of(days)));
        assertFalse(RegionalEvidence.supportsQuantities("सातव्या दिवसांपासून", List.of(weeks)));
        assertFalse(RegionalEvidence.supportsQuantities("७ दिन", List.of(days)));
        assertFalse(RegionalEvidence.supportsQuantities("२१ दिन", List.of(weeks)));
    }

    @Test
    void regionalGenerationPreservesOriginalQuestionAndOnlyReturnsVerifiedProse() {
        var client = new AdvisoryAnswerClient(new ObjectMapper(), (instructions, prompt) -> {
            assertTrue(instructions.contains("Marathi"));
            assertTrue(prompt.contains("भात seed कधी पेरावे?"));
            assertTrue(prompt.contains("रायगड"));
            return """
                    {"answer":"IR64 साठी तपासा [ref_1].","whyThisAdvice":"ref_1 पहा.",
                     "citedChunkIds":["ref_1"],"needsMoreContext":false}
                    """;
        }, null);
        var citation = new AdvisoryCitation("id", "Rice guide", "ICAR", null, 1, "Check IR64", true);
        var service = new AdvisoryService(r -> List.of(new RetrievedChunk("id", "Check IR64", citation, 0.8)),
                client, 0.45);
        var result = service.answer(new AdvisoryRequest("भात seed कधी पेरावे?", "mr",
                new AdvisoryContext("भात", null, null, "रायगड")));
        assertEquals("IR64 साठी तपासा.", result.answer());
        assertEquals("दिलेला स्रोत पहा.", result.whyThisAdvice());
        assertEquals("Rice guide", result.citations().getFirst().title());
    }

    @Test
    void regionalAnswerCannotAddDatesOrLeakInternalMarkers() {
        var citation = new AdvisoryCitation("id", "Rice guide", "ICAR", null, 1, "Sow in June.", true);
        var passage = new RetrievedChunk("id", citation.excerpt(), citation, 0.9);
        for (String answer : List.of("जूनमध्ये पेरा.", "७ दिवसांनी पेरा.")) {
            var client = new AdvisoryAnswerClient(new ObjectMapper(), (instructions, prompt) -> """
                    {"answer":"%s","whyThisAdvice":"स्रोत ref_1 मध्ये जूनचा उल्लेख आहे.",
                     "citedChunkIds":["ref_1"],"needsMoreContext":false}
                    """.formatted(answer), null);
            var service = new AdvisoryService(r -> List.of(passage), client, 0.45);
            var result = service.answer(new AdvisoryRequest("कधी पेरावे?", "mr", null));
            if (answer.startsWith("७")) {
                assertTrue(result.needsMoreContext());
                assertTrue(result.citations().isEmpty());
            } else {
                assertEquals("स्रोतामध्ये जूनचा उल्लेख आहे.", result.whyThisAdvice());
            }
        }
    }

    @Test
    void withholdsEnglishOnlyExplanationsForHindiEvenWithValidReferences() {
        var client = new AdvisoryAnswerClient(new ObjectMapper(), (instructions, prompt) -> """
                {"answer":"जांचें।","whyThisAdvice":"See ref_1 for the reason.",
                 "citedChunkIds":["ref_1"],"needsMoreContext":false}
                """, null);
        var service = new AdvisoryService(r -> List.of(chunk("id", 0.8)), client, 0.45);
        var result = service.answer(new AdvisoryRequest("Check?", "hi", null));
        assertTrue(result.needsMoreContext());
        assertTrue(result.citations().isEmpty());
        assertTrue(result.answer().contains("कृषि"));
    }

    @Test
    void keepsAtlasKeysOutOfThePromptAndMapsOnlyCitedPassagesBackToSources() {
        String first = "a1".repeat(32);
        String second = "b2".repeat(32);
        var client = new AdvisoryAnswerClient(new ObjectMapper(), (instructions, prompt) -> {
            assertFalse(prompt.contains(first));
            assertFalse(prompt.contains(second));
            assertFalse(prompt.contains("source-1"));
            assertTrue(prompt.contains("\"chunkId\":\"ref_2\""));
            return """
                    {"answer":"Inspect the leaves [ref_2]. Keep IR64 and NPK 10-26-26.",
                     "whyThisAdvice":"Based on ref_2, look for spots.",
                     "citedChunkIds":["ref_2"],"needsMoreContext":false}
                    """;
        }, null);
        var service = new AdvisoryService(request -> List.of(chunk(first, 0.94), chunk(second, 0.72)), client, 0.45);
        var result = service.answer(new AdvisoryRequest("What should I check?", "en", null));
        assertEquals("Inspect the leaves. Keep IR64 and NPK 10-26-26.", result.answer());
        assertEquals("Based on the cited source, look for spots.", result.whyThisAdvice());
        assertEquals(1, result.citations().size());
        assertEquals("Tomato guide", result.citations().getFirst().title());
        assertEquals(0.72, result.confidence().score());
    }

    @Test
    void removesOnlyInternalMarkersFromProseAndKeepsCitationMetadata() {
        String key = "ab12".repeat(16);
        var client = new AdvisoryAnswerClient(new ObjectMapper(), (instructions, prompt) -> """
                {"answer":"Inspect IR64 [source: %s]. Check pH 6.5 (ref_1).",
                 "whyThisAdvice":"The guide [ref_1, ref_1] describes IR64.",
                 "citedChunkIds":["ref_1"],"needsMoreContext":false}
                """.formatted(key), null);
        var service = new AdvisoryService(request -> List.of(chunk(key, 0.8)), client, 0.45);
        var result = service.answer(new AdvisoryRequest("Question", "en", null));
        assertEquals("Inspect IR64. Check pH 6.5.", result.answer());
        assertEquals("The guide describes IR64.", result.whyThisAdvice());
        assertEquals("https://example.org/guide", result.citations().getFirst().url());
    }

    @Test
    void rejectsMixedOrUnknownPromptReferencesEvenWhenTheModelGuessesAnAtlasKey() {
        String key = "a1".repeat(32);
        for (String unknown : List.of("ref_3", key)) {
            var client = new AdvisoryAnswerClient(new ObjectMapper(), (instructions, prompt) -> """
                    {"answer":"Unverified.","whyThisAdvice":"Unverified.",
                     "citedChunkIds":["ref_1","%s"],"needsMoreContext":false}
                    """.formatted(unknown), null);
            var service = new AdvisoryService(request -> List.of(chunk(key, 0.88)), client, 0.45);
            var result = service.answer(new AdvisoryRequest("Question", "en", null));
            assertTrue(result.needsMoreContext());
            assertTrue(result.citations().isEmpty());
            assertFalse(result.answer().contains("Unverified"));
        }
    }

    @Test
    void abstainsWhenAllRetrievedChunksAreBelowThreshold() {
        AtlasVectorSearchService vectorSearch = mock(AtlasVectorSearchService.class);
        AdvisoryAnswerClient client = mock(AdvisoryAnswerClient.class);
        when(vectorSearch.search(org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(chunk("chunk-1", 0.44)));
        AdvisoryService service = new AdvisoryService(vectorSearch, client, 0.45);

        AdvisoryResponse response = service.answer(new AdvisoryRequest(
                "leaf spots", "mr", new AdvisoryContext("tomato", "flowering", "kharif", "Nashik")));

        assertEquals("mr", response.language());
        assertTrue(response.needsMoreContext());
        assertTrue(response.citations().isEmpty());
        assertEquals(0.0, response.confidence().score());
        verify(client, never()).generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyMap(),
                org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void returnsOnlyRetrievedCitationsAndRetrievalConfidence() {
        AtlasVectorSearchService vectorSearch = mock(AtlasVectorSearchService.class);
        AdvisoryAnswerClient client = mock(AdvisoryAnswerClient.class);
        RetrievedChunk retrieved = chunk("chunk-1", 0.82);
        when(vectorSearch.search(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(retrieved));
        when(client.generate(org.mockito.ArgumentMatchers.eq("leaf spots"),
                org.mockito.ArgumentMatchers.eq("en"), org.mockito.ArgumentMatchers.anyMap(),
                org.mockito.ArgumentMatchers.eq(List.of(retrieved))))
                .thenReturn(new AdvisoryAnswerClient.GeneratedAdvisory(
                        "Inspect the lower leaves.", "The cited guide describes these symptoms.",
                        List.of("chunk-1"), false));
        AdvisoryService service = new AdvisoryService(vectorSearch, client, 0.45);

        AdvisoryResponse response = service.answer(new AdvisoryRequest(
                "leaf spots", "en", new AdvisoryContext("tomato", "flowering", null, null)));

        assertEquals("Inspect the lower leaves.", response.answer());
        assertEquals("The cited guide describes these symptoms.", response.whyThisAdvice());
        assertEquals(1, response.citations().size());
        assertEquals("source-1", response.citations().getFirst().sourceId());
        assertEquals(0.82, response.confidence().score());
        assertEquals("high", response.confidence().level());
        assertTrue(!response.needsMoreContext());
        verify(vectorSearch).search(new AdvisoryRequest("leaf spots", "en",
                new AdvisoryContext("tomato", "flowering", null, null)));
    }

    @Test
    void replacesModelAnswerWhenItCitesUnknownChunks() {
        AtlasVectorSearchService vectorSearch = mock(AtlasVectorSearchService.class);
        AdvisoryAnswerClient client = mock(AdvisoryAnswerClient.class);
        RetrievedChunk retrieved = chunk("chunk-1", 0.82);
        when(vectorSearch.search(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(retrieved));
        when(client.generate(org.mockito.ArgumentMatchers.eq("leaf spots"),
                org.mockito.ArgumentMatchers.eq("en"), org.mockito.ArgumentMatchers.anyMap(),
                org.mockito.ArgumentMatchers.eq(List.of(retrieved))))
                .thenReturn(new AdvisoryAnswerClient.GeneratedAdvisory(
                        "Use treatment X.", "Unverified source.", List.of("chunk-1", "invented-id"), false));
        AdvisoryService service = new AdvisoryService(vectorSearch, client, 0.45);

        AdvisoryResponse response = service.answer(new AdvisoryRequest("leaf spots", null, null));

        assertTrue(response.needsMoreContext());
        assertTrue(response.citations().isEmpty());
        assertTrue(response.answer().contains("could not find enough"));
        assertTrue(response.whyThisAdvice().contains("could not be tied"));
    }

    private static RetrievedChunk chunk(String id, double score) {
        AdvisoryCitation citation = new AdvisoryCitation(
                "source-1", "Tomato guide", "ICAR", "https://example.org/guide", 4, "Leaf symptoms", false);
        return new RetrievedChunk(id, "Leaf symptoms", citation, score);
    }
}
