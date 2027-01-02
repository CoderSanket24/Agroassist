package com.codersanket.agroassist;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.codersanket.agroassist.dto.AuthResponse;
import com.codersanket.agroassist.dto.DetectionRecord;
import com.codersanket.agroassist.dto.FarmerRegisterRequest;
import com.codersanket.agroassist.dto.WeatherForecastResponse;
import com.codersanket.agroassist.service.AdvisoryAnswerClient;
import com.codersanket.agroassist.service.AtlasVectorSearchService;
import com.codersanket.agroassist.service.DiseaseDetectionService;
import com.codersanket.agroassist.service.SpeechService;
import com.codersanket.agroassist.service.WeatherService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FarmerWorkflowTest {
    @Autowired MockMvc http;
    @Autowired ObjectMapper json;
    @MockitoBean AtlasVectorSearchService search;
    @MockitoBean AdvisoryAnswerClient answers;
    @MockitoBean WeatherService weather;
    @MockitoBean DiseaseDetectionService disease;
    @MockitoBean SpeechService speech;

    @Test
    void askLabelsAGeneralHindiAnswerWithoutAnEvidenceScore() throws Exception {
        String token = register("9100000008");
        when(search.search(any())).thenReturn(List.of());
        when(answers.generalAnswer(eq("गेहूँ की खेती कब शुरू कर सकते हैं?"), eq("hi"), any()))
                .thenReturn("समय स्थानीय मौसम पर निर्भर करता है।");
        http.perform(post("/api/v1/advisories").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                            {"question":"गेहूँ की खेती कब शुरू कर सकते हैं?","language":"hi"}
                            """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generalAi").value(true))
                .andExpect(jsonPath("$.sourceOnly").value(false))
                .andExpect(jsonPath("$.confidence").doesNotExist())
                .andExpect(jsonPath("$.language").value("hi"))
                .andExpect(jsonPath("$.citations").isEmpty())
                .andExpect(jsonPath("$.whyThisAdvice").value(org.hamcrest.Matchers.containsString("गलत")));
    }

    @Test
    void speechRequiresAuthenticationAndValidLanguageAndDoesNotCreateAnAdvisory() throws Exception {
        String token = register("9100000007");
        String endpoint = "/api/v1/speech/transcribe";
        http.perform(multipart(endpoint).file("audio", new byte[]{1}).param("language", "mr"))
                .andExpect(status().isUnauthorized());
        http.perform(multipart(endpoint).file("audio", new byte[]{1}).param("language", "xx")
                        .header("Authorization", token)).andExpect(status().isBadRequest());
        when(speech.transcribe(any(), eq("mr"))).thenReturn(new SpeechService.Transcript("भात", "mr"));
        http.perform(multipart(endpoint).file("audio", new byte[]{1}).param("language", "mr")
                        .header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.text").value("भात"))
                .andExpect(jsonPath("$.language").value("mr"));
        String play = "/api/v1/speech/synthesize";
        http.perform(post(play).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"language\":\"hi\",\"text\":\"धान\"}")).andExpect(status().isUnauthorized());
        http.perform(post(play).contentType(MediaType.APPLICATION_JSON).header("Authorization", token)
                        .content("{\"language\":\"hi\",\"text\":\" \"}")).andExpect(status().isBadRequest());
        when(speech.synthesize(new SpeechService.PlaybackRequest("hi", "धान"))).thenReturn(new byte[]{1, 2});
        http.perform(post(play).contentType(MediaType.APPLICATION_JSON).header("Authorization", token)
                        .content("{\"language\":\"hi\",\"text\":\"धान\"}")).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentType("audio/wav"));
        http.perform(get("/api/v1/dashboard").header("Authorization", token))
                .andExpect(jsonPath("$.activitySummary.totalActivityCount").value(0));
    }

    @Test
    void explicitLoginLanguageOnlyChangesAfterSuccessfulAuthentication() throws Exception {
        String phone = "9100000006";
        String password = UUID.randomUUID().toString();
        var registration = new FarmerRegisterRequest("Farmer", phone, password, null, "mr");
        http.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(registration))).andExpect(status().isCreated());
        loginWithLanguage(phone, "wrong-password", "hi").andExpect(status().isUnauthorized());
        loginWithLanguage(phone, password, "xx").andExpect(status().isBadRequest());
        loginWithLanguage(phone, password, null).andExpect(jsonPath("$.preferredLanguage").value("mr"));
        loginWithLanguage(phone, password, "hi").andExpect(jsonPath("$.preferredLanguage").value("hi"));
        loginWithLanguage(phone, password, null).andExpect(jsonPath("$.preferredLanguage").value("hi"));
        loginWithLanguage(phone, password, "en").andExpect(jsonPath("$.preferredLanguage").value("en"));
    }

    private org.springframework.test.web.servlet.ResultActions loginWithLanguage(
            String phone, String password, String language) throws Exception {
        var payload = new java.util.HashMap<String, String>();
        payload.put("phone", phone);
        payload.put("password", password);
        if (language != null) payload.put("preferredLanguage", language);
        return http.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(payload)));
    }

    @Test
    void languageSurvivesLoginAndRoutesDiseaseAdvice() throws Exception {
        var request = new FarmerRegisterRequest("Farmer", "9100000005", UUID.randomUUID().toString(), null, "hi");
        var result = http.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(request)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.preferredLanguage").value("hi")).andReturn();
        String token = "Bearer " + json.readValue(result.getResponse().getContentAsByteArray(), AuthResponse.class).accessToken();
        http.perform(patch("/api/v1/farmers/me").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"preferredLanguage\":\"mr\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.preferredLanguage").value("mr"));
        http.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(java.util.Map.of("phone", request.phone(), "password", request.password()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.preferredLanguage").value("mr"));
        when(disease.detect(eq("tomato"), any(), any(), any(), any(), eq("mr"))).thenReturn(new DetectionRecord(
                UUID.randomUUID(), "not_detected", "tomato", null, "Retake the photo", "not_applicable", null, null));
        http.perform(multipart("/api/v1/disease/detections").file("image", new byte[]{1})
                        .param("crop", "tomato").param("language", "mr").header("Authorization", token))
                .andExpect(status().isOk());
        http.perform(multipart("/api/v1/disease/detections").file("image", new byte[]{1})
                        .param("crop", "tomato").param("language", "unsupported").header("Authorization", token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void profileChangesAppearOnHomeAndStayPrivate() throws Exception {
        String first = register("9100000001");
        String second = register("9100000002");
        http.perform(get("/api/v1/dashboard")).andExpect(status().isUnauthorized());
        http.perform(patch("/api/v1/farmers/me").header("Authorization", first)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"name":"  Anil  ","district":" Raigad "}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("9100000001"))
                .andExpect(jsonPath("$.name").value("Anil"));
        http.perform(patch("/api/v1/farmers/me").header("Authorization", first)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest());
        http.perform(get("/api/v1/dashboard").header("Authorization", first))
                .andExpect(jsonPath("$.farmerName").value("Anil"))
                .andExpect(jsonPath("$.district").value("Raigad"));
        http.perform(patch("/api/v1/farmers/me").header("Authorization", first)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"district\":\"\"}"))
                .andExpect(status().isOk());
        http.perform(get("/api/v1/farmers/me").header("Authorization", first))
                .andExpect(jsonPath("$.name").value("Anil"))
                .andExpect(jsonPath("$.district").doesNotExist());
        http.perform(get("/api/v1/farmers/me").header("Authorization", second))
                .andExpect(jsonPath("$.name").value("Farmer"))
                .andExpect(jsonPath("$.phone").value("9100000002"));
    }

    @Test
    void homeCountsSuccessfulRequestsAndShowsOnlyTheFarmersTenLatestActivities() throws Exception {
        String first = register("9100000003");
        String second = register("9100000004");
        when(search.search(any()))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))
                .thenReturn(List.of());
        when(weather.getForecast(18.5, 73.8, null, null)).thenReturn(new WeatherForecastResponse(
                new WeatherForecastResponse.Location("Pune", "IN", 18.5, 73.8),
                new WeatherForecastResponse.CurrentConditions("2026-01-01T00:00:00Z", 25, 26, 70, "Clouds",
                        "Cloudy", 803, 2), List.of(), List.of(), "2026-01-01T00:00:00Z", "OpenWeatherMap"));
        when(disease.detect(eq("tomato"), any(), any(), any(), any(), eq("en"))).thenReturn(new DetectionRecord(
                UUID.randomUUID(), "not_detected", "tomato", null, "Retake the photo", "not_applicable", null, null));

        String query = """
                {"question":"Brown spot symptoms?","language":"en","context":{"crop":"rice"}}
                """;
        http.perform(post("/api/v1/advisories").header("Authorization", first)
                        .contentType(MediaType.APPLICATION_JSON).content(query))
                .andExpect(status().isServiceUnavailable());
        for (int i = 0; i < 9; i++) {
            http.perform(post("/api/v1/advisories").header("Authorization", first)
                            .contentType(MediaType.APPLICATION_JSON).content(query))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.needsMoreContext").value(true));
        }
        http.perform(get("/api/v1/weather/forecast?latitude=18.5&longitude=73.8").header("Authorization", first))
                .andExpect(status().isOk());
        http.perform(multipart("/api/v1/disease/detections").file("image", new byte[]{1})
                        .param("crop", "tomato").header("Authorization", first))
                .andExpect(status().isOk());

        http.perform(get("/api/v1/dashboard").header("Authorization", first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activitySummary.advisoryCount").value(9))
                .andExpect(jsonPath("$.activitySummary.weatherCheckCount").value(1))
                .andExpect(jsonPath("$.activitySummary.diseaseDetectionCount").value(1))
                .andExpect(jsonPath("$.activitySummary.totalActivityCount").value(11))
                .andExpect(jsonPath("$.recentActivities.length()").value(10))
                .andExpect(jsonPath("$.recentActivities[0].type").value("diseaseDetection"))
                .andExpect(jsonPath("$.recentActivities[1].type").value("weather"))
                .andExpect(jsonPath("$.recentActivities[2].summary").value("Farming question about rice"));
        http.perform(get("/api/v1/dashboard").header("Authorization", second))
                .andExpect(jsonPath("$.activitySummary.totalActivityCount").value(0))
                .andExpect(jsonPath("$.recentActivities").isEmpty());
    }

    private String register(String phone) throws Exception {
        var request = new FarmerRegisterRequest("Farmer", phone, UUID.randomUUID().toString(), null, "en");
        var result = http.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(request)))
                .andExpect(status().isCreated()).andReturn();
        return "Bearer " + json.readValue(result.getResponse().getContentAsByteArray(), AuthResponse.class).accessToken();
    }
}
