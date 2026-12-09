package com.zhibo.wechat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zhibo.wechat.entity.Conversation;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ConversationMapper extends BaseMapper<Conversation> {
}