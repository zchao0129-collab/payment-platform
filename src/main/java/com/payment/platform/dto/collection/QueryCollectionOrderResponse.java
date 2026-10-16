package com.payment.platform.dto.collection;

/**
 * 查询收款单出参（对齐 queryCollectionOrder outputSchema，金额单位：分）
 */
public record QueryCollectionOrderResponse(
        String outTradeNo,
        String status,
        Long amount,
        Long paidAmount,
        String buyerId,
        String gmtPayment,
        String tradeNo
) {
}
