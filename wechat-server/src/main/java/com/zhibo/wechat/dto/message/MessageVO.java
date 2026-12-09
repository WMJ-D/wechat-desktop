package com.zhibo.wechat.dto.message;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 历史消息视图
 */
@Data
@Builder
public class MessageVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long serverMsgId;
    private String clientMsgId;
    private String conversationType;
    private Long targetId;
    private Long senderId;
    private String senderNickname;
    private String senderAvatar;
    private String msgType;
    private String content;
    private MediaInfo mediaInfo;
    private Long sendTime;
    /** 是否已撤回（撤回后内容为占位文案） */
    private Boolean recalled;
    /**
     * 扩展信息（原样透传 message.extra）：
     * {"mentions":[userId...],"quote":{"msgId":..,"sender":"","text":""},"forward":"摘要"}
     */
    private String extra;

    @Data
    @Builder
    public static class MediaInfo implements Serializable {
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