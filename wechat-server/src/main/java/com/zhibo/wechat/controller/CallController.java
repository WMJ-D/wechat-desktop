package com.zhibo.wechat.controller;

import com.zhibo.wechat.common.Result;
import com.zhibo.wechat.entity.CallRecord;
import com.zhibo.wechat.service.CallService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 通话接口
 */
@RestController
@RequestMapping("/api/v1/calls")
@RequiredArgsConstructor
public class CallController {

    private final CallService callService;

    /** 我的通话记录 */
    @GetMapping("/records")
    public Result<List<CallRecord>> records() {
        return Result.ok(callService.listMyRecords());
    }
}