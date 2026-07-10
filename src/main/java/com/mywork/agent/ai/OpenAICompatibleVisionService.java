package com.mywork.agent.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mywork.agent.config.Config;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

/**
 * 基于 OpenAI 兼容 Chat Completions 接口的视觉服务实现。
 * 兼容：OpenAI gpt-4o、阿里云通义千问 qwen-vl-max、智谱 glm-4v 等。
 */
public class OpenAICompatibleVisionService implements AIService {

    private static final Logger log = LoggerFactory.getLogger(OpenAICompatibleVisionService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Config config;
    private final HttpClient http;
    private final String analysisPrompt;

    public OpenAICompatibleVisionService(Config config) {
        this.config = config;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        this.analysisPrompt = loadResource("prompts/screenshot-analysis.txt");
    }

    @Override
    public AnalysisResult analyzeScreenshot(byte[] imageBytes, String imageFormat) throws Exception {
        String mime = ("png".equalsIgnoreCase(imageFormat)) ? "image/png" : "image/jpeg";
        String dataUrl = "data:" + mime + ";base64," +
                Base64.getEncoder().encodeToString(imageBytes);

        String userContentJson = MAPPER.writeValueAsString(List.of(
                java.util.Map.of("type", "text", "text", analysisPrompt),
                java.util.Map.of("type", "image_url", "image_url",
                        java.util.Map.of("url", dataUrl))
        ));

        String content = callChat(userContentJson, 800);
        if (config.debugPrintAnalysis()) {
            log.info("AI 原始返回: {}", content.length() > 300 ? content.substring(0, 300) + "..." : content);
        }

        String json = extractJson(content);
        JsonNode node = MAPPER.readTree(json);

        AnalysisResult result = new AnalysisResult();
        result.setActivity(text(node, "activity", "无法识别"));
        result.setCategory(text(node, "category", "other"));
        result.setApp(text(node, "app", ""));
        result.setDetail(text(node, "detail", ""));
        result.setConfidence(node.has("confidence") ? node.get("confidence").asDouble() : 0.5);

        List<String> todos = new java.util.ArrayList<>();
        if (node.has("todos") && node.get("todos").isArray()) {
            for (JsonNode t : node.get("todos")) {
                String s = t.asText("").trim();
                if (!s.isEmpty()) todos.add(s);
            }
        }
        result.setTodos(todos);
        return result;
    }

    @Override
    public String generateText(String prompt) throws Exception {
        String userContentJson = MAPPER.writeValueAsString(List.of(
                java.util.Map.of("type", "text", "text", prompt)
        ));
        return callChat(userContentJson, 3000);
    }

    /**
     * 调用 /chat/completions，userContentJson 是 messages[0].content 的 JSON 字符串。
     */
    private String callChat(String userContentJson, int maxTokens) throws Exception {
        String apiKey = config.apiKey();

        String url = config.aiBaseUrl().replaceAll("/+$", "") + "/chat/completions";

        String body = """
                {
                  "model": "%s",
                  "messages": [
                    {"role": "user", "content": %s}
                  ],
                  "max_tokens": %d,
                  "temperature": 0.2
                }
                """.formatted(config.aiModel(), userContentJson, maxTokens);

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(config.aiTimeoutSeconds()))
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));

        // API Key 可选：云服务需要，本地 Ollama 无需鉴权
        if (apiKey != null && !apiKey.isBlank()) {
            reqBuilder.header("Authorization", "Bearer " + apiKey);
        }

        HttpResponse<String> resp = http.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        if (resp.statusCode() >= 400) {
            log.error("AI 调用失败 [{}]: {}", resp.statusCode(),
                    resp.body().length() > 500 ? resp.body().substring(0, 500) + "..." : resp.body());
            throw new RuntimeException("AI 调用失败 HTTP " + resp.statusCode());
        }

        JsonNode root = MAPPER.readTree(resp.body());
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw new RuntimeException("AI 返回无 choices: " + resp.body());
        }
        return choices.get(0).path("message").path("content").asText("");
    }

    /** 从可能带 markdown 代码块的返回中提取 JSON 对象 */
    private String extractJson(String content) {
        if (content == null) return "{}";
        String s = content.trim();
        // 去掉 ```json ... ``` 包裹
        if (s.startsWith("```")) {
            int firstNewline = s.indexOf('\n');
            if (firstNewline > 0) s = s.substring(firstNewline + 1);
            int lastFence = s.lastIndexOf("```");
            if (lastFence >= 0) s = s.substring(0, lastFence);
            s = s.trim();
        }
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return s.substring(start, end + 1);
        }
        return s;
    }

    private String text(JsonNode node, String field, String def) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return def;
        String s = v.asText(def).trim();
        return s.isEmpty() ? def : s;
    }

    private String loadResource(String path) {
        try (var in = getClass().getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                log.warn("未找到资源 {}", path);
                return "请分析这张屏幕截图，描述用户正在做什么，并提取待办事项，输出为JSON。";
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("读取资源 {} 失败", path, e);
            return "请分析这张屏幕截图，描述用户正在做什么，并提取待办事项，输出为JSON。";
        }
    }
}
