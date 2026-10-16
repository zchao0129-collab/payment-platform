package com.payment.platform.dto.collection;

/**
 * 查询收款单入参（outTradeNo 与 orderId 二选一）
 */
public record QueryCollectionOrderRequest(
        String outTradeNo,
        String orderId
) {
}
