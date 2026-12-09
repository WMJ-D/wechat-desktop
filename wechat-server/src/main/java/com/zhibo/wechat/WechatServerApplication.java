package com.zhibo.wechat;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 即时通信聊天桌面 APP 后端启动类
 */
@EnableAsync
@EnableScheduling
@SpringBootApplication
@MapperScan("com.zhibo.wechat.mapper")
public class WechatServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(WechatServerApplication.class, args);
    }
}