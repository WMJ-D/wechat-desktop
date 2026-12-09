package com.zhibo.wechat.dto.friend;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 好友分组视图（含分组下的好友）
 */
@Data
@Builder
public class FriendGroupVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;
    private String name;
    /** 0默认 1自定义 */
    private Integer groupType;
    private Integer sort;
    private List<FriendVO> friends;
}