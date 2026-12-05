package com.readverse.content.constant;

/**
 * 作者状态常量（content_author.status，单级审核语义）。
 */
public final class AuthorStatus {

    /** 审核通过 */
    public static final String APPROVED = "APPROVED";
    /** 审核驳回 */
    public static final String REJECTED = "REJECTED";

    private AuthorStatus() {
    }
}
