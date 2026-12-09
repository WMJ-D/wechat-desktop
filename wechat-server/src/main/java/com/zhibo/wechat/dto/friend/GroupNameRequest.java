package com.zhibo.wechat.dto.friend;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 新建/重命名分组请求
 */
@Data
public class GroupNameRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotBlank(message = "分组名称不能为空")
    @Size(min = 1, max = 20, message = "分组名称需为 1~20 个字符")
    private String name;
}