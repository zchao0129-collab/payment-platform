package com.payment.platform.dto.collection;

/**
 * 退款入参（outTradeNo 与 orderId 二选一；refundAmount 不传则全额退款）
 *
 * @param refundAmount 退款金额（分）
 */
public record RefundOrderRequest(
        String outTradeNo,
        String orderId,
        Long refundAmount,
        String reason
) {
}
