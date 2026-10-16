package com.payment.platform.dto.alipay;

/**
 * alipay.trade.cancel 结果
 *
 * @param action   撤销动作: close-关闭
 * @param retryFlag 是否需要重试: Y/N
 */
public record AlipayTradeCloseResult(
        boolean success,
        String code,
        String msg,
        String action,
        String retryFlag
) {

    public static AlipayTradeCloseResult error(String code, String msg) {
        return new AlipayTradeCloseResult(false, code, msg, null, null);
    }
}
