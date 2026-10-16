package com.payment.platform.dto.collection;

/**
 * 创建收款单出参（对齐 createCollectionOrder outputSchema）
 */
public record CreateCollectionOrderResponse(
        String orderId,
        String outTradeNo,
        String qrCode,
        String payUrl,
        String status,
        String expireTime
) {
}
