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
 * 用户实体
 */
@Data
@TableName("user")
public class User implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 登录账号（忽略大小写唯一） */
    private String account;

    /** 昵称 */
    private String nickname;

    /** BCrypt 密码哈希 */
    private String passwordHash;

    /** 头像 URL */
    private String avatar;

    /** 绑定手机号（未绑定为 null，全局唯一） */
    private String phone;

    /** 状态：1正常 0禁用 */
    private Integer status;

    /** 登录锁定截止时间 */
    private LocalDateTime lockUntil;

    /** 云空间已用字节数 */
    private Long cloudUsedBytes;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}