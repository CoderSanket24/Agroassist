package com.codersanket.agroassist.service;

import static com.codersanket.agroassist.service.AdvisoryModelConfig.Provider.AUTO;
import static com.codersanket.agroassist.service.AdvisoryModelConfig.Provider.GEMINI;
import static com.codersanket.agroassist.service.AdvisoryModelConfig.Provider.GROQ;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

class AdvisoryModelConfigTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ANSWER = """
            {"answer":"Check the report","whyThisAdvice":"Measurement missing",
             "citedChunkIds":["page-1"],"needsMoreContext":true}
            """;
    private static final AdvisoryAnswerClient.Model UNEXPECTED = (instructions, prompt) -> {
        throw new AssertionError("Unexpected provider call");
    };
    private static final AdvisoryAnswerClient.Model SUCCESS = (instructions, prompt) -> {
        assertEquals("instructions", instructions);
        assertEquals("question", prompt);
        return ANSWER;
    };

    @Test
    void selectsTheConfiguredProviderAndPrefersGroqInAutoMode() {
        for (var client : List.of(
                AdvisoryModelConfig.select(JSON, AUTO, true, SUCCESS, UNEXPECTED),
                AdvisoryModelConfig.select(JSON, AUTO, true, null, SUCCESS),
                AdvisoryModelConfig.select(JSON, GEMINI, true, UNEXPECTED, SUCCESS),
                AdvisoryModelConfig.select(JSON, GROQ, false, SUCCESS, null))) {
            var result = client.requestAdvisory("instructions", "question");
            assertEquals(new AdvisoryAnswerClient.GeneratedAdvisory(
                    "Check the report", "Measurement missing", List.of("page-1"), true), result);
        }
    }

    @Test
    void missingKeysFailOnlyWhenGenerationIsRequested() {
        for (var client : List.of(
                AdvisoryModelConfig.select(JSON, GROQ, true, null, UNEXPECTED),
                AdvisoryModelConfig.select(JSON, GEMINI, true, UNEXPECTED, null),
                AdvisoryModelConfig.select(JSON, AUTO, true, null, null))) {
            assertError(HttpStatus.SERVICE_UNAVAILABLE, client);
        }
    }

    @Test
    void retriesTheSamePromptOnTemporaryFailuresOnlyWhenEnabled() {
        for (var error : List.of(new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS),
                new HttpClientErrorException(HttpStatus.REQUEST_TIMEOUT),
                new HttpServerErrorException(HttpStatus.BAD_GATEWAY), new ResourceAccessException("timeout"))) {
            AdvisoryAnswerClient.Model failure = (instructions, prompt) -> { throw error; };
            var client = AdvisoryModelConfig.select(JSON, AUTO, true, failure, SUCCESS);
            assertEquals("Check the report", client.requestAdvisory("instructions", "question").answer());
            assertError(HttpStatus.BAD_GATEWAY, AdvisoryModelConfig.select(JSON, GROQ, false, failure, UNEXPECTED));
        }
    }

    @Test
    void rejectsBadCredentialsAndMalformedAnswersWithoutFallback() {
        AdvisoryAnswerClient.Model denied = (instructions, prompt) -> {
            throw new HttpClientErrorException(HttpStatus.UNAUTHORIZED);
        };
        assertError(HttpStatus.BAD_GATEWAY, AdvisoryModelConfig.select(JSON, GROQ, true, denied, UNEXPECTED));
        for (String invalid : List.of("not json", "{}", ANSWER.replace("true", "\"true\""),
                ANSWER.replace("\"page-1\"", "123"))) {
            assertError(HttpStatus.BAD_GATEWAY, AdvisoryModelConfig.select(JSON, AUTO, true,
                    (instructions, prompt) -> invalid, UNEXPECTED));
        }
    }

    @Test
    void treatsOnlyExplicitUncitedEmptyAnswersWithAnExplanationAsAbstentions() {
        String blank = ANSWER.replace("Check the report", "");
        String declined = blank.replace("\"page-1\"", "");
        var client = AdvisoryModelConfig.select(JSON, AUTO, true, (i, p) -> declined, UNEXPECTED);
        var result = client.requestAdvisory("instructions", "question");
        assertEquals("Measurement missing", result.whyThisAdvice());
        assertEquals(List.of(), result.citedChunkIds());
        assertTrue(result.needsMoreContext());
        for (String invalid : List.of(blank, declined.replace("true", "false"),
                declined.replace("Measurement missing", ""))) {
            assertError(HttpStatus.BAD_GATEWAY, AdvisoryModelConfig.select(JSON, AUTO, true,
                    (i, p) -> invalid, UNEXPECTED));
        }
    }

    @Test
    void groqUsesStrictSchemaAndRejectsTruncationAndRefusal() {
        var builder = RestClient.builder().baseUrl("https://example.test/v1");
        var server = MockRestServiceServer.bindTo(builder).build();
        for (String outcome : List.of("stop", "length", "refusal")) {
            boolean refused = outcome.equals("refusal");
            var message = refused
                    ? Map.of("content", ANSWER, "refusal", "refused") : Map.of("content", ANSWER);
            String response = JSON.writeValueAsString(Map.of("choices", List.of(
                    Map.of("finish_reason", refused ? "stop" : outcome, "message", message))));
            server.expect(requestTo("https://example.test/v1/chat/completions"))
                    .andExpect(content().json("""
                            {"model":"test-model","messages":[{"role":"system","content":"instructions"},
                            {"role":"user","content":"question"}],"response_format":{"type":"json_schema",
                            "json_schema":{"strict":true,"schema":{"additionalProperties":false}}}}
                            """))
                    .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        }
        var groq = new GroqAnswerClient(builder.build(), "test-model");
        var client = AdvisoryModelConfig.select(JSON, AUTO, true, groq, UNEXPECTED);
        assertEquals("Check the report", client.requestAdvisory("instructions", "question").answer());
        assertError(HttpStatus.BAD_GATEWAY, client);
        assertError(HttpStatus.BAD_GATEWAY, client);
        server.verify();
    }

    @Test
    void fallbackSendsOnlyTheIntendedKeyToEachProvider() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new CopyOnWriteArrayList<String>();
        var response = JSON.writeValueAsBytes(Map.of("candidates", List.of(Map.of(
                "content", Map.of("parts", List.of(Map.of("text", ANSWER)))))));
        server.createContext("/", exchange -> {
            try (exchange) {
                var headers = exchange.getRequestHeaders();
                var path = exchange.getRequestURI().getPath();
                calls.add(path + " " + headers.getFirst("Authorization") + " " + headers.getFirst("x-goog-api-key"));
                exchange.getRequestBody().readAllBytes();
                if (path.startsWith("/groq/")) {
                    exchange.sendResponseHeaders(429, -1);
                } else {
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                }
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            Duration timeout = Duration.ofSeconds(5);
            var settings = new AdvisoryModelConfig.Settings(new AdvisoryModelConfig.Selection(AUTO, true),
                    new AdvisoryModelConfig.Endpoint("first", "gpt", base + "/groq/", timeout, timeout),
                    new AdvisoryModelConfig.Endpoint("second", "flash", base + "/gemini", timeout, timeout));
            var client = new AdvisoryModelConfig().advisoryAnswerClient(JSON, settings);
            assertEquals("Check the report", client.requestAdvisory("instructions", "question").answer());
            assertEquals(List.of("/groq/chat/completions Bearer first null",
                    "/gemini/flash:generateContent null second"), calls);
        } finally {
            server.stop(0);
        }
    }

    private static void assertError(HttpStatus status, AdvisoryAnswerClient client) {
        var error = assertThrows(ResponseStatusException.class,
                () -> client.requestAdvisory("instructions", "question"));
        assertEquals(status, error.getStatusCode());
    }
}
