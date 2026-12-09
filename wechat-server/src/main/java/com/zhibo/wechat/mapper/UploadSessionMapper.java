package com.zhibo.wechat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zhibo.wechat.entity.UploadSession;
import org.apache.ibatis.annotations.Mapper;

/**
 * 分片上传会话 Mapper
 */
@Mapper
public interface UploadSessionMapper extends BaseMapper<UploadSession> {
}
