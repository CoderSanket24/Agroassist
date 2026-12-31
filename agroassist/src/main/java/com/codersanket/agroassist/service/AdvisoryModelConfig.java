package com.codersanket.agroassist.service;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ReactorClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AdvisoryModelConfig.Settings.class)
class AdvisoryModelConfig {
    enum Provider { AUTO, GROQ, GEMINI }

    @ConfigurationProperties("services")
    record Settings(Selection llm, Endpoint groq, Endpoint gemini) {}

    record Selection(Provider provider, boolean geminiFallback) {}

    record Endpoint(String apiKey, String model, String baseUrl, Duration connectTimeout, Duration readTimeout) {
        AdvisoryAnswerClient.Model client(Provider provider) {
            return apiKey == null || apiKey.isBlank() ? null
                    : AdvisoryModelConfig.model(provider, model, apiKey, baseUrl, connectTimeout, readTimeout);
        }

        @Override
        public String toString() {
            return "Endpoint[model=" + model + "]";
        }
    }

    @Bean
    AdvisoryAnswerClient advisoryAnswerClient(ObjectMapper json, Settings settings) {
        var selection = settings.llm();
        return select(json, selection.provider(), selection.geminiFallback(),
                settings.groq().client(Provider.GROQ), settings.gemini().client(Provider.GEMINI));
    }

    static AdvisoryAnswerClient select(ObjectMapper json, Provider provider, boolean fallback,
            AdvisoryAnswerClient.Model groq, AdvisoryAnswerClient.Model gemini) {
        boolean useGroq = provider == Provider.GROQ || (provider == Provider.AUTO && groq != null);
        var primary = useGroq ? groq : gemini;
        if (primary == null) {
            primary = (instructions, prompt) -> {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "The selected advisory provider has no API key configured");
            };
        }
        return new AdvisoryAnswerClient(json, primary, useGroq && fallback ? gemini : null);
    }

    static AdvisoryAnswerClient.Model model(Provider provider, String model, String key, String url,
            Duration connect, Duration read) {
        var factory = new ReactorClientHttpRequestFactory();
        factory.setConnectTimeout(connect);
        factory.setReadTimeout(read);
        var builder = RestClient.builder().requestFactory(factory).baseUrl(url.replaceAll("/+$", ""));
        return switch (provider) {
            case GROQ -> new GroqAnswerClient(builder.defaultHeaders(h -> h.setBearerAuth(key)).build(), model);
            case GEMINI -> new GeminiAnswerClient(builder.defaultHeader("x-goog-api-key", key).build(), model);
            case AUTO -> throw new IllegalArgumentException("Select a concrete provider first");
        };
    }
}
