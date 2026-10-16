package com.payment.platform.dto.collection;

/**
 * 创建收款单入参（对齐 MCP 工具 createCollectionOrder inputSchema）
 *
 * @param amount        收款金额（分）
 * @param subject       收款事由/商品标题
 * @param outTradeNo    商户订单号（可选，不传则服务端生成）
 * @param expireMinutes 有效期（分钟），默认 15
 * @param scene         precreate-扫码 / wap-手机网站跳转，默认 precreate
 * @param notifyUrl     可选：支付结果异步通知地址
 */
public record CreateCollectionOrderRequest(
        Long amount,
        String subject,
        String outTradeNo,
        Integer expireMinutes,
        String scene,
        String notifyUrl
) {
}
