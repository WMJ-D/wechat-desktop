package com.zhibo.wechat.service.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.config.AiProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * 大模型 HTTP 客户端（OpenAI 兼容接口）
 * <p>仅负责协议层：拼装 /chat/completions 请求、解析 SSE 流与错误；
 * 业务编排（上下文、工具调用）由 {@link AiAgentService} 负责。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LlmClient {

    private final AiProperties properties;
    private final ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /** 补全接口地址：已含 /chat/completions 时原样返回 */
    public static String resolveUrl(String base) {
        String b = base == null ? "" : base.trim().replaceAll("/+$", "");
        if (b.isEmpty()) {
            return "";
        }
        return b.matches("(?i).*/chat/completions") ? b : b + "/chat/completions";
    }

    /**
     * 流式对话：逐块回调文本增量与工具调用片段。
     *
     * @param aborted 中止标记，返回 true 时停止读取流
     */
    public void chatCompletionStream(List<Map<String, Object>> messages,
                                     List<Map<String, Object>> tools,
                                     StreamConsumer consumer,
                                     BooleanSupplier aborted) {
        HttpResponse<InputStream> response = requestCompletion(messages, tools, true,
                HttpResponse.BodyHandlers.ofInputStream());
        String contentType = response.headers().firstValue("content-type").orElse("");
        try (InputStream body = response.body()) {
            if (!contentType.contains("text/event-stream")) {
                // 部分服务商即使 stream=true 也直接返回完整 JSON
                emitFromJson(readUtf8(body), consumer);
                return;
            }
            parseSse(body, consumer, aborted);
        } catch (BizException error) {
            throw error;
        } catch (Exception error) {
            throw wrapNetwork(error, true);
        }
    }

    private <T> HttpResponse<T> requestCompletion(List<Map<String, Object>> messages,
                                                  List<Map<String, Object>> tools,
                                                  boolean stream,
                                                  HttpResponse.BodyHandler<T> handler) {
        String url = resolveUrl(properties.getBaseUrl());
        if (url.isEmpty()) {
            throw new BizException(ErrorCode.AI_NOT_CONFIGURED);
        }
        if (properties.getApiKey() == null || properties.getApiKey().isBlank()) {
            throw new BizException(ErrorCode.AI_NOT_CONFIGURED);
        }
        if (properties.getModel() == null || properties.getModel().isBlank()) {
            throw new BizException(ErrorCode.AI_NOT_CONFIGURED);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", properties.getModel());
        payload.put("messages", messages);
        payload.put("temperature", properties.getTemperature());
        payload.put("max_tokens", properties.getMaxTokens());
        payload.put("stream", stream);
        if (tools != null && !tools.isEmpty()) {
            payload.put("tools", tools);
            payload.put("tool_choice", "auto");
        }

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(stream
                            ? properties.getStreamTimeoutSeconds()
                            : properties.getTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .header("Accept", stream ? "text/event-stream" : "application/json")
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                    .build();
        } catch (Exception error) {
            throw new BizException(ErrorCode.AI_UPSTREAM_ERROR, "大模型请求体序列化失败");
        }

        HttpResponse<T> response;
        try {
            response = httpClient.send(request, handler);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw wrapNetwork(error, stream);
        } catch (Exception error) {
            throw wrapNetwork(error, stream);
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw toUpstreamError(response.statusCode(), readErrorBody(response.body()));
        }
        return response;
    }

    private BizException toUpstreamError(int status, String text) {
        String msg = text;
        try {
            JsonNode data = objectMapper.readTree(text == null || text.isBlank() ? "{}" : text);
            JsonNode err = data.path("error").path("message");
            if (!err.isMissingNode() && !err.isNull()) {
                msg = err.asText();
            } else if (data.hasNonNull("message")) {
                msg = data.get("message").asText();
            }
        } catch (Exception ignored) {
            // 非 JSON 响应：保留原始文本
        }
        if (msg != null && msg.length() > 300) {
            msg = msg.substring(0, 300);
        }
        if (status == 401) {
            return new BizException(ErrorCode.AI_UPSTREAM_ERROR, "模型接口鉴权失败（401），请检查服务端配置的 API Key");
        }
        if (status == 404) {
            return new BizException(ErrorCode.AI_UPSTREAM_ERROR, "模型接口地址不存在（404），请检查服务端配置的 API 地址与模型名称");
        }
        return new BizException(ErrorCode.AI_UPSTREAM_ERROR, "模型接口错误（HTTP " + status + "）：" + msg);
    }

    private void parseSse(InputStream body, StreamConsumer consumer, BooleanSupplier aborted) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            if (aborted != null && aborted.getAsBoolean()) {
                return;
            }
            StreamChunk chunk = parseLine(line);
            if (chunk != null) {
                consumer.accept(chunk);
            }
        }
    }

    private StreamChunk parseLine(String raw) {
        if (raw == null) {
            return null;
        }
        String line = raw.trim();
        if (line.isEmpty() || line.startsWith(":") || !line.startsWith("data:")) {
            return null;
        }
        String payload = line.substring(5).trim();
        if (payload.isEmpty() || "[DONE]".equals(payload)) {
            return null;
        }
        JsonNode json;
        try {
            json = objectMapper.readTree(payload);
        } catch (Exception error) {
            return null;
        }
        JsonNode delta = json.path("choices").path(0).path("delta");
        String content = delta.path("content").isTextual() ? delta.get("content").asText() : "";
        List<Map<String, Object>> toolCalls = null;
        JsonNode toolNode = delta.get("tool_calls");
        if (toolNode != null && toolNode.isArray() && toolNode.size() > 0) {
            toolCalls = objectMapper.convertValue(toolNode,
                    new TypeReference<List<Map<String, Object>>>() {
                    });
        }
        if (content.isEmpty() && toolCalls == null) {
            return null;
        }
        return new StreamChunk(content, toolCalls);
    }

    /** 非 SSE 的完整 JSON 响应：一次性吐出正文与工具调用 */
    private void emitFromJson(String text, StreamConsumer consumer) throws Exception {
        JsonNode data;
        try {
            data = objectMapper.readTree(text);
        } catch (Exception error) {
            throw new BizException(ErrorCode.AI_UPSTREAM_ERROR, "模型返回无法解析的内容");
        }
        JsonNode msg = data.path("choices").path(0).path("message");
        if (msg.isMissingNode() || msg.isNull()) {
            throw new BizException(ErrorCode.AI_UPSTREAM_ERROR, "模型返回结果为空");
        }
        if (msg.path("content").isTextual()) {
            String content = msg.get("content").asText();
            if (content != null && !content.isEmpty()) {
                consumer.accept(new StreamChunk(content, null));
            }
        }
        JsonNode toolNode = msg.get("tool_calls");
        if (toolNode != null && toolNode.isArray() && toolNode.size() > 0) {
            List<Map<String, Object>> calls = new ArrayList<>();
            int i = 0;
            for (JsonNode tc : toolNode) {
                Map<String, Object> item = objectMapper.convertValue(tc,
                        new TypeReference<Map<String, Object>>() {
                        });
                item.put("index", i++);
                calls.add(item);
            }
            consumer.accept(new StreamChunk("", calls));
        }
    }

    private String readUtf8(InputStream body) throws Exception {
        return new String(body.readAllBytes(), StandardCharsets.UTF_8);
    }

    private String readErrorBody(Object body) {
        try {
            if (body instanceof String text) {
                return text == null ? "" : text;
            }
            if (body instanceof InputStream in) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            return body == null ? "" : String.valueOf(body);
        } catch (Exception error) {
            return "";
        }
    }

    private BizException wrapNetwork(Exception error, boolean stream) {
        if (error instanceof BizException biz) {
            return biz;
        }
        int timeout = stream ? properties.getStreamTimeoutSeconds() : properties.getTimeoutSeconds();
        Throwable cause = error;
        while (cause != null) {
            if (cause instanceof HttpTimeoutException) {
                return new BizException(ErrorCode.AI_UPSTREAM_ERROR,
                        "模型响应超时（" + timeout + " 秒），请稍后重试");
            }
            if (cause instanceof ConnectException
                    || String.valueOf(cause.getMessage()).contains("Connection refused")) {
                return new BizException(ErrorCode.AI_UPSTREAM_ERROR, "无法连接模型服务，请检查服务端配置的 API 地址");
            }
            cause = cause.getCause();
        }
        String message = error.getMessage();
        if (message != null && (message.contains("timed out") || message.contains("timeout")
                || message.contains("Timeout"))) {
            return new BizException(ErrorCode.AI_UPSTREAM_ERROR,
                    "模型响应超时（" + timeout + " 秒），请稍后重试");
        }
        return new BizException(ErrorCode.AI_UPSTREAM_ERROR,
                "模型请求失败：" + (message == null ? "网络异常" : message));
    }

    @FunctionalInterface
    public interface StreamConsumer {
        void accept(StreamChunk chunk) throws Exception;
    }

    /** 流式增量：文本片段 + 工具调用片段（可能为 null） */
    public record StreamChunk(String content, List<Map<String, Object>> toolCalls) {
    }
}
