package com.zhibo.wechat.dto.user;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 用户资料卡：聊天里点头像/昵称时展示，不包含密码等敏感字段。
 */
@Data
@Builder
public class UserCardVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long userId;
    /** 登录账号，作为「微信号」展示 */
    private String account;
    private String nickname;
    private String avatar;
    /** 已脱敏手机号 */
    private String phone;
    /** 我给他的备注 */
    private String remark;
    /** 是否已是好友 */
    private Boolean friend;
    /** 是否自己 */
    private Boolean self;
    /** 共同群聊名称 */
    private List<String> commonGroups;
    private Integer commonGroupCount;
    /** 可见动态数量 */
    private Integer momentCount;
    /** 动态缩略图（最多 3 张） */
    private List<String> momentThumbs;
}
