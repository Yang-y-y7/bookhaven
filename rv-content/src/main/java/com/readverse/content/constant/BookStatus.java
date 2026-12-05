package com.readverse.content.constant;

/**
 * 书籍状态常量（content_book.status）。
 * 状态机：DRAFT ⇄ ON_SHELF ⇄ OFF_SHELF，publish 为唯一上架通道。
 */
public final class BookStatus {

    /** 草稿（新建默认） */
    public static final String DRAFT = "DRAFT";
    /** 已上架（发布） */
    public static final String ON_SHELF = "ON_SHELF";
    /** 已下架 */
    public static final String OFF_SHELF = "OFF_SHELF";

    private BookStatus() {
    }
}
