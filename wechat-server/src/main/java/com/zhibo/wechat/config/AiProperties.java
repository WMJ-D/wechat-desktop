package com.zhibo.wechat.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 助手大模型配置
 * <p>仅由服务端配置文件 / 环境变量注入，前端只能读取「是否已配置」状态，
 * 不提供任何修改入口，API Key 也不会回传客户端。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "wechat.ai")
public class AiProperties {

    /** 是否启用 AI 助手 */
    private boolean enabled = true;

    /** OpenAI 兼容接口地址（填到 /v1 即可，自动补全 /chat/completions） */
    private String baseUrl = "";

    /** API Key */
    private String apiKey = "";

    /** 模型名称 */
    private String model = "";

    /** 采样温度 0~2 */
    private double temperature = 0.3;

    /** 单次回复最大 tokens */
    private int maxTokens = 1200;

    /** Agent 工具调用最大轮数 */
    private int maxRounds = 6;

    /** 参与上下文的历史消息条数 */
    private int historyLimit = 20;

    /** 非流式请求超时（秒） */
    private int timeoutSeconds = 60;

    /** 流式请求超时（秒） */
    private int streamTimeoutSeconds = 120;

    /** 是否已配置完整（地址 + Key + 模型） */
    public boolean configured() {
        return notBlank(baseUrl) && notBlank(apiKey) && notBlank(model);
    }

    /** 是否可用：已启用且配置完整 */
    public boolean available() {
        return enabled && configured();
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
