package com.readverse.crawl.service;

/**
 * 采集同步机审拒绝异常：区分"内容命中敏感词整本拒绝"与普通同步失败，
 * run() 据此聚合被拒书籍清单并写入任务 message（重试据此跳过，防永久失败循环）。
 */
public class SyncRejectedException extends RuntimeException {

    public SyncRejectedException(String message) {
        super(message);
    }
}
