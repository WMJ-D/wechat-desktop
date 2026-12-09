package com.zhibo.wechat.common;

import lombok.Getter;

/**
 * 业务错误码枚举
 * <p>
 * 段位约定：
 * 200     成功
 * 400/401/403/404/429/500  通用 HTTP 语义错误
 * 1xxx    认证/账号
 * 2xxx    好友
 * 3xxx    好友分组
 * 4xxx    群聊
 * 5xxx    好友动态
 * 6xxx    云端文件
 * 7xxx    音视频通话
 * 8xxx    消息/媒体
 * 9xxx    AI 助手
 * </p>
 */
@Getter
public enum ErrorCode {

    // ===== 通用 =====
    SUCCESS(200, "success"),
    PARAM_ERROR(400, "参数错误"),
    UNAUTHORIZED(401, "未登录或登录已过期"),
    FORBIDDEN(403, "无权限访问"),
    NOT_FOUND(404, "资源不存在"),
    TOO_MANY_REQUESTS(429, "请求过于频繁"),
    SYSTEM_ERROR(500, "服务器内部错误"),

    // ===== 认证 / 账号（1xxx） =====
    ACCOUNT_OCCUPIED(1001, "账号已被占用"),
    PASSWORD_NOT_MATCH(1002, "两次密码不一致"),
    PASSWORD_TOO_WEAK(1003, "密码复杂度不足，需 8~32 位且同时包含字母和数字"),
    ACCOUNT_OR_PASSWORD_WRONG(1004, "账号或密码错误"),
    LOGIN_LOCKED(1005, "登录尝试过多，账号已临时锁定"),
    TOKEN_EXPIRED(1006, "登录已过期，请重新登录"),
    TOKEN_REVOKED(1007, "登录状态已失效"),
    USER_NOT_FOUND(1008, "用户不存在"),
    ACCOUNT_FORMAT_ERROR(1009, "账号格式错误，需 4~20 位字母、数字或下划线"),
    /** 手机号已被其他用户绑定 */
    PHONE_ALREADY_BOUND(1010, "该手机号已被其他用户绑定"),
    /** 手机号格式非法 */
    PHONE_FORMAT_INVALID(1011, "手机号格式错误"),
    /** 昵称非法 */
    NICKNAME_INVALID(1012, "昵称需为 1~20 个字符"),
    /** 资料更新内容为空 */
    PROFILE_EMPTY(1013, "昵称与手机号不能同时为空"),
    /** 头像文件类型非法 */
    AVATAR_TYPE_INVALID(1014, "头像必须是图片文件"),
    /** 头像文件超出大小上限 */
    AVATAR_TOO_LARGE(1015, "头像文件不能超过 5MB"),

    // ===== 好友（2xxx） =====
    CANNOT_ADD_SELF(2001, "不能添加自己为好友"),
    ALREADY_FRIEND(2002, "对方已是您的好友"),
    REQUEST_PENDING(2003, "申请正在等待处理，请勿重复发送"),
    REQUEST_NOT_FOUND(2004, "好友申请不存在或已失效"),
    REQUEST_FORBIDDEN(2005, "您无权处理该好友申请"),
    NOT_FRIEND(2006, "对方不是您的好友"),
    VERIFY_MESSAGE_TOO_LONG(2007, "验证说明不能超过 100 字"),

    // ===== 好友分组（3xxx） =====
    GROUP_NAME_DUPLICATED(3001, "分组名称已存在"),
    GROUP_DEFAULT_PROTECTED(3002, "默认分组不可删除或重命名"),
    FRIEND_GROUP_NOT_FOUND(3003, "分组不存在"),
    FRIEND_GROUP_NAME_INVALID(3004, "分组名称需为 1~20 个字符"),

    // ===== 群聊（4xxx） =====
    GROUP_MEMBER_NOT_ENOUGH(4001, "初始成员不足，至少选择 2 名好友"),
    GROUP_OWNER_ONLY(4002, "仅群主可执行此操作"),
    GROUP_NOT_IN_OR_DISSOLVED(4003, "您已退出该群或该群已解散"),
    GROUP_NAME_INVALID(4004, "群名称需为 1~30 个字符"),
    GROUP_NOT_FOUND(4005, "群聊不存在"),
    GROUP_MEMBER_INVALID(4006, "部分成员已不是您的好友"),
    /** 群已解散，禁止继续发送消息（spec 5.4.3.2） */
    GROUP_DISSOLVED(4007, "该群已解散"),
    GROUP_ADMIN_ONLY(4008, "仅群主或管理员可执行此操作"),
    GROUP_MEMBER_NOT_FOUND(4009, "该用户不在群内"),

    // ===== 好友动态（5xxx） =====
    MOMENT_CONTENT_INVALID(5001, "动态内容为空或超出限制"),
    MOMENT_NOT_FOUND(5002, "动态不存在或您无权查看"),
    MOMENT_NOT_AUTHOR(5003, "仅作者可删除该动态"),
    MOMENT_COMMENT_INVALID(5004, "评论内容为空或超出限制"),

    // ===== 云端文件（6xxx） =====
    CLOUD_QUOTA_NOT_ENOUGH(6001, "云端空间不足"),
    CLOUD_FILE_TOO_LARGE(6002, "文件大小超过上限"),
    CLOUD_FILE_NOT_FOUND(6003, "文件不存在或您无权访问"),
    CLOUD_FILE_EMPTY(6004, "文件内容不能为空"),
    CLOUD_UPLOAD_SESSION_INVALID(6005, "上传会话不存在或已失效"),
    CLOUD_FILE_MD5_MISMATCH(6006, "文件完整性校验失败"),

    // ===== 通话（7xxx） =====
    CALL_TARGET_OFFLINE(7001, "对方当前不在线"),
    CALL_TARGET_BUSY(7002, "对方正在通话中"),
    CALL_NOT_FOUND(7003, "通话不存在或已结束"),
    CALL_NOT_FRIEND(7004, "仅支持与好友通话"),
    CALL_SELF_FORBIDDEN(7005, "不能呼叫自己"),
    CALL_ALREADY_IN_CALL(7006, "您正在通话中"),

    // ===== 消息 / 媒体（8xxx） =====
    MSG_CONTENT_INVALID(8001, "消息内容为空或超出长度限制"),
    MSG_MEDIA_NOT_READY(8002, "媒体文件尚未上传完成"),
    MSG_TOO_LONG(8003, "文字消息长度需为 1~5000 字符"),
    MEDIA_NOT_FOUND(8004, "媒体文件不存在"),
    MEDIA_FORBIDDEN(8005, "您无权访问该媒体文件"),
    VOICE_DURATION_INVALID(8006, "语音时长需为 1~60 秒"),
    WS_MESSAGE_INVALID(8007, "消息格式非法"),
    WS_UNKNOWN_TYPE(8008, "不支持的消息类型"),
    MSG_NOT_FOUND(8009, "消息不存在"),
    MSG_RECALL_NOT_ALLOWED(8010, "该消息不能撤回"),
    MSG_RECALL_TIMEOUT(8011, "超过 2 分钟的消息不能撤回"),

    // ===== AI 助手（9xxx） =====
    AI_NOT_CONFIGURED(9001, "尚未配置大模型，请联系管理员在服务端配置 wechat.ai"),
    AI_DISABLED(9002, "AI 助手已停用"),
    AI_CONVERSATION_NOT_FOUND(9003, "AI 会话不存在"),
    AI_MESSAGE_INVALID(9004, "提问内容为空或超出长度限制"),
    AI_UPSTREAM_ERROR(9005, "大模型服务调用失败");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}