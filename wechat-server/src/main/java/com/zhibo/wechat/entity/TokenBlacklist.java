package com.zhibo.wechat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * JWT 令牌黑名单
 */
@Data
@TableName("token_blacklist")
public class TokenBlacklist implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** JWT jti */
    private String tokenId;

    private Long userId;

    /** 令牌原过期时间 */
    private LocalDateTime expireTime;

    private LocalDateTime createTime;
}