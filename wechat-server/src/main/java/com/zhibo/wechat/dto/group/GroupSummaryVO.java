package com.zhibo.wechat.dto.group;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 群摘要视图（我加入的群列表）
 */
@Data
@Builder
public class GroupSummaryVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 群ID */
    private Long id;
    /** 群名称 */
    private String name;
    /** 群主用户ID */
    private Long ownerId;
    /** 群头像 */
    private String avatar;
    /** 群状态：1正常 2已解散 */
    private Integer groupStatus;
    /** 在群成员数 */
    private Integer memberCount;
    /** 本人入群时间 */
    private LocalDateTime joinTime;
}
