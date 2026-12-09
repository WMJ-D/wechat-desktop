package com.zhibo.wechat.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.Result;
import com.zhibo.wechat.service.AiService;
import com.zhibo.wechat.service.ai.AiAgentService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AI 助手接口
 * <p>大模型配置仅由服务端配置文件注入，此处不提供任何配置修改入口。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
public class AiController {

    /** SSE 心跳间隔（毫秒）：防止代理层因空闲断开长连接 */
    private static final int HEARTBEAT_MS = 15_000;

    private final AiService aiService;
    private final AiAgentService agentService;
    private final ObjectMapper objectMapper;

    /** AI 助手状态：是否启用 / 是否已配置 / 模型名 */
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.ok(aiService.status());
    }

    /** AI 会话列表 */
    @GetMapping("/conversations")
    public Result<List<Map<String, Object>>> conversations() {
        return Result.ok(aiService.listConversations());
    }

    /** AI 会话详情（含消息列表） */
    @GetMapping("/conversations/{id}")
    public Result<Map<String, Object>> conversation(@PathVariable Long id) {
        return Result.ok(aiService.conversationDetail(id));
    }

    /** 删除 AI 会话 */
    @DeleteMapping("/conversations/{id}")
    public Result<Void> deleteConversation(@PathVariable Long id) {
        aiService.deleteConversation(id);
        return Result.ok();
    }

    /**
     * 流式对话（SSE）
     * <p>事件：meta（会话ID）/ delta（文本增量）/ tool（工具轨迹）/
     * navigate（页面跳转）/ done（最终结果）/ error（错误）。</p>
     */
    @PostMapping("/chat/stream")
    public void chatStream(@RequestBody(required = false) Map<String, Object> body,
                           HttpServletResponse response) throws IOException {
        AiService.PreparedChat prepared;
        try {
            prepared = aiService.prepareChat(body);
        } catch (BizException error) {
            writeJson(response, Result.fail(error.getCode(), error.getMessage(), error.getData()));
            return;
        } catch (Exception error) {
            writeJson(response, Result.fail(500, error.getMessage() == null ? "请求失败" : error.getMessage()));
            return;
        }

        response.setContentType("text/event-stream; charset=utf-8");
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("Connection", "keep-alive");
        response.setHeader("X-Accel-Buffering", "no");
        response.flushBuffer();

        AtomicBoolean closed = new AtomicBoolean(false);
        PrintWriter writer = response.getWriter();
        Thread heartbeat = new Thread(() -> {
            while (!closed.get()) {
                try {
                    Thread.sleep(HEARTBEAT_MS);
                    synchronized (writer) {
                        if (!closed.get()) {
                            writer.write(": ping\n\n");
                            writer.flush();
                        }
                    }
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Exception ignored) {
                    return;
                }
            }
        }, "ai-sse-heartbeat");
        heartbeat.setDaemon(true);
        heartbeat.start();

        try {
            send(writer, closed, "meta", Map.of("conversationId", prepared.conversationId()));
            AiAgentService.AgentHooks hooks = new AiAgentService.AgentHooks(
                    content -> send(writer, closed, "delta", Map.of("content", content)),
                    tool -> send(writer, closed, "tool", tool),
                    nav -> send(writer, closed, "navigate", nav),
                    closed::get
            );
            AiAgentService.AgentResult result = agentService.run(
                    prepared.userId(), prepared.nickname(), prepared.history(), prepared.message(), hooks);
            aiService.persistAssistant(prepared.conversationId(), result.reply(),
                    result.trace(), result.navigate(), result.refresh());
            send(writer, closed, "done", Map.of(
                    "reply", result.reply(),
                    "trace", result.trace(),
                    "navigate", result.navigate(),
                    "refresh", result.refresh()
            ));
        } catch (Exception error) {
            log.error("[ai] 流式对话失败: {}", error.getMessage());
            send(writer, closed, "error", Map.of(
                    "message", error.getMessage() == null ? "AI 服务异常" : error.getMessage()));
        } finally {
            closed.set(true);
            heartbeat.interrupt();
            try {
                writer.flush();
            } catch (Exception ignored) {
                // 客户端已断开
            }
        }
    }

    private void send(PrintWriter writer, AtomicBoolean closed, String event, Object data) {
        if (closed.get()) {
            return;
        }
        synchronized (writer) {
            writer.write("event: " + event + "\n");
            writer.write("data: " + toJson(data) + "\n\n");
            writer.flush();
        }
    }

    private String toJson(Object data) {
        try {
            return objectMapper.writeValueAsString(data);
        } catch (Exception error) {
            return "{}";
        }
    }

    private void writeJson(HttpServletResponse response, Result<?> body) throws IOException {
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(toJson(body));
    }
}
