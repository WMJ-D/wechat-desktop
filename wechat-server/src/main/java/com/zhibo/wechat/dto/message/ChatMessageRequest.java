package com.zhibo.wechat.dto.message;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 聊天消息发送请求（WebSocket payload）
 */
@Data
public class ChatMessageRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotBlank(message = "clientMsgId 不能为空")
    @Size(max = 64)
    private String clientMsgId;

    @NotBlank(message = "会话类型不能为空")
    @Pattern(regexp = "^(PRIVATE|GROUP)$")
    private String conversationType;

    @NotNull(message = "目标ID不能为空")
    private Long targetId;

    @NotBlank(message = "消息类型不能为空")
    @Pattern(regexp = "^(TEXT|EMOJI|VOICE|VIDEO|FILE|CALL|MOMENT|FORWARD)$")
    private String msgType;

    private String content;

    private MediaInfoDTO mediaInfo;

    /**
     * 扩展信息（JSON 对象，可选）：
     * {"mentions":[userId...],"quote":{"msgId":..,"sender":"","text":""},
     *  "moment":{"momentId":..,"authorName":"","text":"","thumbFileId":""}}
     * 群聊 @ 提及、引用回复、动态分享快照都通过该字段透传。
     */
    private JsonNode extra;

    @Data
    public static class MediaInfoDTO implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        private String fileId;
        private Integer duration;
        private String fileName;
        private Long fileSize;
        private String mimeType;
        private Integer width;
        private Integer height;
    }
}