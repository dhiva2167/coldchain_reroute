package com.coldchain.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Holds app configuration like the optional Gemini API key and sensor webhook secret.
 * Notice you don't need to fill in LLM_API_KEY to run locally - the Java fallback works offline.
 */
@Component
public class AppProperties {

    // PASTE YOUR GEMINI/OPENAI KEY IN `.env` AS `LLM_API_KEY=...` OR IN `application.properties`
    @Value("${app.llm.api-key:}")
    private String llmApiKey;

    @Value("${app.llm.base-url:https://generativelanguage.googleapis.com/v1beta/openai}")
    private String llmBaseUrl;

    @Value("${app.llm.model:gemini-2.5-flash}")
    private String llmModel;

    @Value("${app.llm.min-confidence:0.75}")
    private double minAiConfidence;

    @Value("${app.sensor.webhook-secret:coldchain-local-sensor-secret}")
    private String sensorWebhookSecret;

    @Value("${app.osrm.enabled:true}")
    private boolean osrmEnabled;

    @Value("${app.osrm.base-url:https://router.project-osrm.org}")
    private String osrmBaseUrl;

    public String getLlmApiKey() {
        return llmApiKey == null ? "" : llmApiKey.trim();
    }

    public boolean hasLlmKey() {
        return !getLlmApiKey().isEmpty();
    }

    public String getLlmBaseUrl() {
        return llmBaseUrl.replaceAll("/+$", "");
    }

    public String getLlmModel() {
        return llmModel.trim();
    }

    public double getMinAiConfidence() {
        return minAiConfidence;
    }

    public String getSensorWebhookSecret() {
        return sensorWebhookSecret;
    }

    public boolean isOsrmEnabled() {
        return osrmEnabled;
    }

    public String getOsrmBaseUrl() {
        return osrmBaseUrl.replaceAll("/+$", "");
    }
}
