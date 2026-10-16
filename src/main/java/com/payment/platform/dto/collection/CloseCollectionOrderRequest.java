package com.payment.platform.dto.collection;

/**
 * 关闭收款单入参（outTradeNo 与 orderId 二选一）
 */
public record CloseCollectionOrderRequest(
        String outTradeNo,
        String orderId
) {
}
