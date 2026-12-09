package com.zhibo.wechat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zhibo.wechat.entity.TokenBlacklist;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface TokenBlacklistMapper extends BaseMapper<TokenBlacklist> {
}