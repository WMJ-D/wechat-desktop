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
 * 通话记录
 */
@Data
@TableName("call_record")
public class CallRecord implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int TYPE_VOICE = 1;
    public static final int TYPE_VIDEO = 2;

    public static final int RESULT_ANSWERED = 1;
    public static final int RESULT_REJECTED = 2;
    public static final int RESULT_CANCELED = 3;
    public static final int RESULT_NO_ANSWER = 4;
    public static final int RESULT_BUSY = 5;
    public static final int RESULT_NETWORK_ERROR = 6;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 通话UUID */
    private String callId;

    private Long callerId;

    private Long calleeId;

    /** 1语音 2视频 */
    private Integer callType;

    /** 1已接通 2拒绝 3取消 4未接听 5忙线 6异常结束 */
    private Integer callResult;

    private Integer durationSeconds;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}