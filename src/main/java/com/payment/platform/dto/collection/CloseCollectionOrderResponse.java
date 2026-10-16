package com.payment.platform.dto.collection;

/**
 * 关闭收款单出参
 */
public record CloseCollectionOrderResponse(
        String orderId,
        String outTradeNo,
        String status
) {
}
