package com.zhibo.wechat.common;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collections;
import java.util.List;

/**
 * 通用分页数据结构
 */
@Data
public class PageData<T> implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 当前页数据 */
    private List<T> list;

    /** 总记录数 */
    private long total;

    /** 当前页码（从 1 开始） */
    private long page;

    /** 每页大小 */
    private long size;

    /** 是否还有更多 */
    private boolean hasMore;

    public static <T> PageData<T> of(List<T> list, long total, long page, long size) {
        PageData<T> p = new PageData<>();
        p.setList(list == null ? Collections.emptyList() : list);
        p.setTotal(total);
        p.setPage(page);
        p.setSize(size);
        p.setHasMore(page * size < total);
        return p;
    }

    public static <T> PageData<T> empty(long page, long size) {
        return of(Collections.emptyList(), 0, page, size);
    }
}