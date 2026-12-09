package com.zhibo.wechat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zhibo.wechat.entity.Message;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface MessageMapper extends BaseMapper<Message> {
}