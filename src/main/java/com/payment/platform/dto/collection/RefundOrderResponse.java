package com.payment.platform.dto.collection;

/**
 * 退款出参
 */
public record RefundOrderResponse(
        String orderId,
        String outTradeNo,
        Long refundAmount,
        String status
) {
}
