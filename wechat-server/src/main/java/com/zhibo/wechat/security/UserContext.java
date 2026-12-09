package com.zhibo.wechat.security;

/**
 * 当前登录用户上下文（ThreadLocal）
 * 由 JwtAuthFilter 在请求进入时填充，请求结束时清除
 */
public final class UserContext {

    private static final ThreadLocal<Long> USER_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> TOKEN_JTI = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(Long userId, String jti) {
        USER_ID.set(userId);
        TOKEN_JTI.set(jti);
    }

    /** 获取当前用户ID；未登录返回 null */
    public static Long getUserId() {
        return USER_ID.get();
    }

    /** 获取当前用户ID，未登录抛异常 */
    public static Long requireUserId() {
        Long uid = USER_ID.get();
        if (uid == null) {
            throw new IllegalStateException("当前未登录");
        }
        return uid;
    }

    public static String getJti() {
        return TOKEN_JTI.get();
    }

    public static void clear() {
        USER_ID.remove();
        TOKEN_JTI.remove();
    }
}