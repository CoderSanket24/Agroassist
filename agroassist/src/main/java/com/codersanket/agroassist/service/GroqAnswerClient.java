package com.codersanket.agroassist.service;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

record GroqAnswerClient(RestClient client, String model) implements AdvisoryAnswerClient.Model {
    private static final Map<String, Object> SCHEMA = Map.of(
            "type", "object", "additionalProperties", false,
            "properties", Map.of(
                    "answer", Map.of("type", "string"),
                    "whyThisAdvice", Map.of("type", "string"),
                    "citedChunkIds", Map.of("type", "array", "items", Map.of("type", "string")),
                    "needsMoreContext", Map.of("type", "boolean")),
            "required", List.of("answer", "whyThisAdvice", "citedChunkIds", "needsMoreContext"));

    @Override
    public String complete(String instructions, String prompt) {
        var request = Map.of(
                "model", model,
                "messages", List.of(Map.of("role", "system", "content", instructions),
                        Map.of("role", "user", "content", prompt)),
                "temperature", 0.2, "max_completion_tokens", 1200, "reasoning_effort", "low",
                "response_format", Map.of("type", "json_schema",
                        "json_schema", Map.of("name", "advisory", "strict", true, "schema", SCHEMA)));
        JsonNode response = client.post().uri("/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request).retrieve().body(JsonNode.class);
        var choice = response == null ? null : response.path("choices").path(0);
        if (choice == null || !"stop".equals(choice.path("finish_reason").asString(""))
                || !choice.path("message").path("content").isTextual()
                || choice.path("message").hasNonNull("refusal")) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The advisory provider returned no complete answer");
        }
        return choice.path("message").path("content").asString();
    }
}
