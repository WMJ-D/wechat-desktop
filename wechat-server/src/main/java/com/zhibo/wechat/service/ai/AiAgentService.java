package com.zhibo.wechat.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhibo.wechat.config.AiProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * AI Agent 编排：系统提示词 + 多轮上下文 + 工具调用循环
 * <p>大模型每轮可能要求调用工具，工具结果回灌后再继续提问，
 * 直到模型给出最终回复或达到最大轮数。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiAgentService {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final LlmClient llmClient;
    private final AiToolService aiToolService;
    private final AiProperties properties;
    private final ObjectMapper objectMapper;

    /**
     * 执行一次完整的 Agent 对话。
     *
     * @param userId   当前用户ID（工具执行的身份）
     * @param nickname 当前用户昵称（用于系统提示词）
     * @param history  历史上下文（role/content）
     * @param message  本次用户提问
     * @param hooks    流式回调（文本增量 / 工具轨迹 / 页面跳转 / 中止标记）
     */
    public AgentResult run(Long userId, String nickname, List<Map<String, Object>> history,
                           String message, AgentHooks hooks) {
        AgentHooks h = hooks == null ? AgentHooks.NOOP : hooks;
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", buildSystemPrompt(nickname)));
        if (history != null) {
            messages.addAll(history);
        }
        messages.add(Map.of("role", "user", "content", message));

        List<Map<String, Object>> trace = new ArrayList<>();
        List<Map<String, Object>> navigate = new ArrayList<>();
        Set<String> refresh = new LinkedHashSet<>();
        StringBuilder fullText = new StringBuilder();
        List<Map<String, Object>> tools = aiToolService.toolDefs();
        int maxRounds = Math.max(1, properties.getMaxRounds());

        for (int round = 0; round < maxRounds; round++) {
            if (h.isAborted()) {
                return new AgentResult(fullText.toString().trim(), trace, navigate, new ArrayList<>(refresh), true);
            }
            StringBuilder roundText = new StringBuilder();
            List<Map<String, Object>> callsAcc = new ArrayList<>();
            llmClient.chatCompletionStream(messages, tools, chunk -> {
                if (chunk.content() != null && !chunk.content().isEmpty()) {
                    roundText.append(chunk.content());
                    fullText.append(chunk.content());
                    h.onDelta(chunk.content());
                }
                if (chunk.toolCalls() != null) {
                    mergeToolCalls(callsAcc, chunk.toolCalls());
                }
            }, h::isAborted);

            List<Map<String, Object>> calls = new ArrayList<>();
            for (Map<String, Object> call : callsAcc) {
                if (call != null) {
                    calls.add(call);
                }
            }
            if (calls.isEmpty()) {
                String reply = fullText.toString().trim();
                if (reply.isEmpty()) {
                    reply = "我暂时无法回答这个问题，请换一种说法试试。";
                }
                return new AgentResult(reply, trace, navigate, new ArrayList<>(refresh), false);
            }

            Map<String, Object> assistant = new LinkedHashMap<>();
            assistant.put("role", "assistant");
            assistant.put("content", roundText.toString());
            assistant.put("tool_calls", calls);
            messages.add(assistant);

            for (Map<String, Object> call : calls) {
                Map<String, Object> fn = asMap(call.get("function"));
                String name = String.valueOf(fn.getOrDefault("name", ""));
                Map<String, Object> args;
                try {
                    args = objectMapper.readValue(String.valueOf(fn.getOrDefault("arguments", "{}")),
                            new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
                            });
                } catch (Exception error) {
                    args = Map.of();
                }
                Map<String, Object> result;
                try {
                    result = aiToolService.exec(name, args, userId);
                } catch (Exception error) {
                    log.warn("[ai] 工具执行失败 name={}, msg={}", name, error.getMessage());
                    result = new LinkedHashMap<>();
                    result.put("ok", false);
                    result.put("summary", AiToolService.TOOL_TITLES.getOrDefault(name, name) + "执行失败");
                    result.put("error", error.getMessage() == null ? "执行失败" : error.getMessage());
                }
                Map<String, Object> toolInfo = new LinkedHashMap<>();
                toolInfo.put("name", name);
                toolInfo.put("title", AiToolService.TOOL_TITLES.getOrDefault(name, name));
                toolInfo.put("args", args);
                toolInfo.put("ok", !Boolean.FALSE.equals(result.get("ok")));
                Object summary = result.get("summary");
                if (summary == null) {
                    summary = result.get("error");
                }
                toolInfo.put("summary", summary == null ? "" : String.valueOf(summary));
                trace.add(toolInfo);
                h.onTool(toolInfo);

                if (result.get("navigate") instanceof Map<?, ?> navMap) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> nav = (Map<String, Object>) navMap;
                    navigate.add(nav);
                    h.onNavigate(nav);
                }
                if (result.get("refresh") instanceof List<?> list) {
                    for (Object item : list) {
                        if (item != null) {
                            refresh.add(String.valueOf(item));
                        }
                    }
                }
                Map<String, Object> toolMsg = new LinkedHashMap<>();
                toolMsg.put("role", "tool");
                toolMsg.put("tool_call_id", call.get("id"));
                toolMsg.put("content", toJson(result));
                messages.add(toolMsg);
            }
        }

        String reply = fullText.toString().trim();
        String stop = "这个需求需要的操作步骤过多，已自动停止。请拆分成更简单的查询或操作后重试。";
        reply = reply.isEmpty() ? stop : reply + "\n\n" + stop;
        return new AgentResult(reply, trace, navigate, new ArrayList<>(refresh), false);
    }

    private String buildSystemPrompt(String nickname) {
        String time = LocalDateTime.now().format(DATE_TIME);
        String name = nickname == null || nickname.isBlank() ? "当前用户" : nickname;
        return """
                你是「微信 IM」内置的 AI 助手，服务于用户本人的聊天、好友、群聊、动态与云盘管理。
                当前用户：%s；当前时间：%s。

                ## 能力
                1. 数据查询：我的概况、好友列表、我加入的群、群成员、聊天记录（最近消息 / 关键词搜索）、未读会话明细、待处理好友申请、通话记录、好友动态、云盘文件。
                2. 找人：search_users 按账号或昵称搜索用户并返回关系状态。
                3. 页面导航：按用户意图调用 navigate_page 打开功能页面，或用 open_chat 打开与某人/某群的聊天窗口。
                4. 业务办理：给好友或群发消息（send_message）、设置好友备注（set_friend_remark）。

                ## 规则
                - 所有数据必须来自工具返回结果，禁止编造；查不到就如实说明。
                - 用户ID、群ID 等标识不要臆测：先用查询工具拿到 ID，再执行后续操作。
                - 写操作（发消息、改备注）前先确认必要参数；参数缺失时先询问用户，不要臆测。
                - 发消息属于真实发送，必须在用户明确表达「发送/帮我发」意图且内容明确时才执行。
                - 查询结果较多时只展示最关键的部分（最多 10 条），其余用"共 N 条"概括。
                - 日期时间使用 YYYY-MM-DD HH:mm 格式。
                - 使用简体中文，回答简洁、结构清晰，可用短列表。
                - 不要输出工具调用的技术细节，用一句话说明查询或操作结果即可。
                """.formatted(name, time);
    }

    /** 合并流式分片里的 tool_calls（按 index 拼接 name 与 arguments） */
    @SuppressWarnings("unchecked")
    private void mergeToolCalls(List<Map<String, Object>> acc, List<Map<String, Object>> deltas) {
        if (deltas == null) {
            return;
        }
        for (Map<String, Object> d : deltas) {
            int idx = d.get("index") instanceof Number number ? number.intValue() : acc.size();
            while (acc.size() <= idx) {
                acc.add(null);
            }
            Map<String, Object> item = acc.get(idx);
            if (item == null) {
                item = new LinkedHashMap<>();
                item.put("id", "");
                item.put("type", "function");
                Map<String, Object> fn = new LinkedHashMap<>();
                fn.put("name", "");
                fn.put("arguments", "");
                item.put("function", fn);
                acc.set(idx, item);
            }
            if (d.get("id") != null) {
                item.put("id", String.valueOf(d.get("id")));
            }
            if (d.get("type") != null) {
                item.put("type", String.valueOf(d.get("type")));
            }
            Map<String, Object> fn = (Map<String, Object>) item.get("function");
            Map<String, Object> deltaFn = asMap(d.get("function"));
            Object name = deltaFn.get("name");
            if (name != null) {
                String n = String.valueOf(name);
                String cur = String.valueOf(fn.getOrDefault("name", ""));
                if (cur.isEmpty()) {
                    fn.put("name", n);
                } else if (!cur.endsWith(n)) {
                    fn.put("name", cur + n);
                }
            }
            Object arguments = deltaFn.get("arguments");
            if (arguments != null) {
                fn.put("arguments", String.valueOf(fn.getOrDefault("arguments", "")) + arguments);
            }
        }
    }

    private Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> casted = (Map<String, Object>) map;
            return casted;
        }
        return Map.of();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception error) {
            return "{}";
        }
    }

    /**
     * Agent 执行结果
     *
     * @param refresh 需要前端刷新的数据域：chat / friends / groups / moments / cloud
     */
    public record AgentResult(String reply,
                              List<Map<String, Object>> trace,
                              List<Map<String, Object>> navigate,
                              List<String> refresh,
                              boolean aborted) {
    }

    /** 流式回调钩子 */
    public static class AgentHooks {
        public static final AgentHooks NOOP = new AgentHooks(c -> {
        }, t -> {
        }, n -> {
        }, () -> false);

        private final Consumer<String> onDelta;
        private final Consumer<Map<String, Object>> onTool;
        private final Consumer<Map<String, Object>> onNavigate;
        private final BooleanSupplier aborted;

        public AgentHooks(Consumer<String> onDelta,
                          Consumer<Map<String, Object>> onTool,
                          Consumer<Map<String, Object>> onNavigate,
                          BooleanSupplier aborted) {
            this.onDelta = onDelta == null ? c -> {
            } : onDelta;
            this.onTool = onTool == null ? t -> {
            } : onTool;
            this.onNavigate = onNavigate == null ? n -> {
            } : onNavigate;
            this.aborted = aborted == null ? () -> false : aborted;
        }

        public void onDelta(String content) {
            onDelta.accept(content);
        }

        public void onTool(Map<String, Object> tool) {
            onTool.accept(tool);
        }

        public void onNavigate(Map<String, Object> nav) {
            onNavigate.accept(nav);
        }

        public boolean isAborted() {
            return aborted.getAsBoolean();
        }
    }
}
