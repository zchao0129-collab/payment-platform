package com.payment.platform.dto.alipay;

/**
 * alipay.trade.refund 结果
 *
 * @param fundChange 是否发生资金变动: Y/N
 * @param refundFee  退款总金额（元字符串）
 * @param tradeNo    支付宝交易号
 */
public record AlipayTradeRefundResult(
        boolean success,
        String code,
        String msg,
        String fundChange,
        String refundFee,
        String tradeNo
) {

    public static AlipayTradeRefundResult error(String code, String msg) {
        return new AlipayTradeRefundResult(false, code, msg, null, null, null);
    }
}
