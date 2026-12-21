package com.payment.platform.dto.wechat;

/**
 * 微信支付订单查询（GET /v3/pay/transactions/out-trade-no/{out_trade_no}）结果
 *
 * @param tradeState   交易状态: SUCCESS/REFUND/NOTPAY/CLOSED/REVOKED/USERPAYING/PAYERROR
 * @param transactionId 微信支付订单号
 * @param totalFen      订单金额（分，字符串）
 * @param currency      币种
 */
public record WechatOrderQueryResult(
        boolean success,
        String code,
        String msg,
        String tradeState,
        String transactionId,
        String totalFen,
        String currency
) {

    public static WechatOrderQueryResult error(String code, String msg) {
        return new WechatOrderQueryResult(false, code, msg, null, null, null, null);
    }
}
