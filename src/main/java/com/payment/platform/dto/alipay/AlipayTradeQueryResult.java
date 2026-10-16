package com.payment.platform.dto.alipay;

/**
 * alipay.trade.query 结果
 *
 * @param tradeStatus    交易状态: WAIT_BUYER_PAY/TRADE_SUCCESS/TRADE_FINISHED/TRADE_CLOSED
 * @param tradeNo        支付宝交易号
 * @param buyerUserId    付款人支付宝用户号（服务端自行脱敏）
 * @param gmtPayment     支付时间（支付宝返回字符串）
 * @param totalAmount    订单金额（元字符串）
 * @param buyerPayAmount 实付金额（元字符串）
 */
public record AlipayTradeQueryResult(
        boolean success,
        String code,
        String msg,
        String tradeStatus,
        String tradeNo,
        String buyerUserId,
        String gmtPayment,
        String totalAmount,
        String buyerPayAmount
) {

    public static AlipayTradeQueryResult error(String code, String msg) {
        return new AlipayTradeQueryResult(false, code, msg, null, null, null, null, null, null);
    }
}
