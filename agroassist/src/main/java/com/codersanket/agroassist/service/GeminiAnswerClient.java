package com.codersanket.agroassist.service;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

record GeminiAnswerClient(RestClient client, String model) implements AdvisoryAnswerClient.Model {

    private static final Map<String, Object> RESPONSE_SCHEMA = Map.of(
            "type", "OBJECT",
            "properties", Map.of(
                    "answer", Map.of("type", "STRING"),
                    "whyThisAdvice", Map.of("type", "STRING"),
                    "citedChunkIds", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")),
                    "needsMoreContext", Map.of("type", "BOOLEAN")),
            "required", List.of("answer", "whyThisAdvice", "citedChunkIds", "needsMoreContext"));

    @Override
    public String complete(String instructions, String prompt) {
        Map<String, Object> request = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", instructions))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", prompt)))),
                "generationConfig", Map.of(
                        "responseMimeType", "application/json",
                        "responseSchema", RESPONSE_SCHEMA,
                        "temperature", 0.2,
                        "maxOutputTokens", 1200,
                        "thinkingConfig", Map.of("thinkingLevel", "low")));

        JsonNode response = client.post()
                .uri("/{model}:generateContent", model)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(JsonNode.class);
        return extractText(response);
    }

    private String extractText(JsonNode response) {
        JsonNode parts = response == null ? null : response.path("candidates").path(0).path("content").path("parts");
        if (parts == null || !parts.isArray()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The advisory model returned no answer content");
        }
        StringBuilder text = new StringBuilder();
        parts.forEach(part -> {
            if (part.hasNonNull("text")) {
                text.append(part.get("text").asText());
            }
        });
        if (text.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The advisory model returned empty answer content");
        }
        return text.toString();
    }
}
