package com.zhibo.wechat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 消息
 */
@Data
@TableName("message")
public class Message implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int TYPE_TEXT = 1;
    public static final int TYPE_EMOJI = 2;
    public static final int TYPE_VOICE = 3;
    public static final int TYPE_VIDEO = 4;
    public static final int TYPE_FILE = 5;
    public static final int TYPE_CALL = 6;
    /** 动态分享卡片：content 存 momentId，extra 存动态快照 */
    public static final int TYPE_MOMENT = 7;
    /** 合并转发的聊天记录：content 为摘要，extra 存 forwardBundle 消息快照数组 */
    public static final int TYPE_FORWARD = 8;

    public static final int STATUS_SENT = 1;
    /** 已撤回 */
    public static final int STATUS_RECALLED = 2;
    /** 撤回后展示的占位文案 */
    public static final String RECALLED_CONTENT = "[已撤回]";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 客户端消息ID（UUID，幂等键） */
    private String clientMsgId;

    /** 1单聊 2群聊 */
    private Integer conversationType;

    private Long conversationId;

    private Long senderId;

    /** 单聊接收者 */
    private Long receiverId;

    /** 群聊群ID */
    private Long groupId;

    /** 1文字 2表情 3语音 4视频 5文件 6通话 */
    private Integer msgType;

    private String content;

    private Long mediaId;

    /**
     * 扩展信息（JSON 字符串）：
     * {"mentions":[userId...],"quote":{"msgId":..,"sender":"","text":""},"forward":"摘要"}
     */
    private String extra;

    private Integer status;

    private LocalDateTime sendTime;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}