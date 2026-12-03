package vn.rikkei.libra.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.rikkei.libra.common.BusinessException;

/** Gọi LLM qua API Chat Completions kiểu OpenAI; mọi lỗi mạng/HTTP/quá giờ đều thành 503 AI_UNAVAILABLE. */
@Component
public class LlmClient {

    private static final long MAX_RETRY_AFTER_SECONDS = 3;

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int timeoutSeconds;

    public LlmClient(ObjectMapper objectMapper,
                     @Value("${llm.base-url}") String baseUrl,
                     @Value("${llm.api-key}") String apiKey,
                     @Value("${llm.model}") String model,
                     @Value("${llm.timeout-seconds}") int timeoutSeconds) {
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.timeoutSeconds = timeoutSeconds;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(timeoutSeconds))
                .build();
    }

    public String model() {
        return model;
    }

    /** Trả về choices[0].message.content; nội dung rỗng nghĩa là phản hồi không dùng được. */
    public String chat(String systemPrompt, String userPrompt) {
        String requestJson = buildRequestBody(systemPrompt, userPrompt);
        HttpResponse<String> response = send(requestJson);
        if (response.statusCode() == 429) {
            sleepBeforeRetry(response);
            response = send(requestJson);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw unavailable("Dịch vụ AI trả mã lỗi " + response.statusCode());
        }
        try {
            JsonNode content = objectMapper.readTree(response.body())
                    .path("choices").path(0).path("message").path("content");
            return content.isTextual() ? content.asText() : "";
        } catch (JsonProcessingException e) {
            return "";
        }
    }

    private String buildRequestBody(String systemPrompt, String userPrompt) {
        Map<String, Object> body = Map.of(
                "model", model,
                "temperature", 0.2,
                "response_format", Map.of("type", "json_object"),
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)));
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw unavailable("Không dựng được yêu cầu gửi AI");
        }
    }

    private HttpResponse<String> send(String requestJson) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                    .build();
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw unavailable("Dịch vụ AI không phản hồi trong thời gian chờ");
        } catch (IOException e) {
            throw unavailable("Không gọi được dịch vụ AI");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable("Yêu cầu AI bị ngắt");
        } catch (IllegalArgumentException e) {
            throw unavailable("Cấu hình địa chỉ dịch vụ AI không hợp lệ");
        }
    }

    private void sleepBeforeRetry(HttpResponse<String> response) {
        long seconds = 1;
        String retryAfter = response.headers().firstValue("Retry-After").orElse(null);
        if (retryAfter != null) {
            try {
                seconds = Long.parseLong(retryAfter.trim());
            } catch (NumberFormatException ignored) {
                // Retry-After dạng ngày giờ: dùng mặc định 1 giây
            }
        }
        long waitMillis = Math.max(0, Math.min(seconds, MAX_RETRY_AFTER_SECONDS)) * 1000L;
        try {
            Thread.sleep(waitMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable("Yêu cầu AI bị ngắt");
        }
    }

    private BusinessException unavailable(String message) {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", message);
    }
}
