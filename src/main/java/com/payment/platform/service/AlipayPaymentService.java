package com.payment.platform.service;

import com.payment.platform.dto.alipay.AlipayTradeCloseResult;
import com.payment.platform.dto.alipay.AlipayTradeQueryResult;
import com.payment.platform.dto.alipay.AlipayTradeRefundResult;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 支付宝支付服务 — 构建支付请求、验证回调签名
 */
public interface AlipayPaymentService {

    /**
     * 构建手机网站支付（WAP）请求，返回支付宝收银台自动提交表单
     *
     * @param orderNo     商户订单号
     * @param amount      支付金额
     * @param productName 商品名称（拼接在配置 subject 之后）
     * @param returnUrl   支付完成后回跳页面（前端）
     * @return { "alipayForm": "<form>...</form>", "orderNo": "..." }
     */
    Map<String, String> buildWapPay(String orderNo, BigDecimal amount, String productName, String returnUrl);

    /**
     * 用指定配置构建手机网站支付（WAP）请求（测试/指定配置下单用）
     *
     * @param configId 支付宝配置 ID，为 null 时按启用配置权重选取
     * @return { "alipayForm": "<form>...</form>", "orderNo": "..." }
     */
    Map<String, String> buildWapPay(String orderNo, BigDecimal amount, String productName, String returnUrl, Long configId);

    /**
     * 构建当面付（F2F）预下单请求，返回二维码内容
     *
     * @param orderNo     商户订单号
     * @param amount      支付金额
     * @param productName 商品名称（拼接在配置 subject 之后）
     * @return { "qrCode": "https://qr.alipay.com/...", "orderNo": "..." }
     */
    Map<String, String> buildF2FPay(String orderNo, BigDecimal amount, String productName);

    /**
     * 用指定配置构建当面付（F2F）预下单请求（测试/指定配置下单用）
     *
     * @param configId 支付宝配置 ID，为 null 时按启用配置权重选取
     * @return { "qrCode": "https://qr.alipay.com/...", "orderNo": "..." }
     */
    Map<String, String> buildF2FPay(String orderNo, BigDecimal amount, String productName, Long configId);

    /**
     * 解析当前应使用的支付宝交易类型：按权重取一个启用配置并返回其 tradeType（旧数据无值视为 WAP）。
     * 无启用配置时返回 null。
     */
    String resolveTradeType();

    /**
     * 验证支付宝异步通知签名
     *
     * @param params 通知参数
     * @return true 验签通过
     */
    boolean verifyNotifySign(Map<String, String> params);

    /**
     * 验证支付宝同步回跳参数签名
     *
     * @param params 回跳参数
     * @return true 验签通过
     */
    boolean verifyReturnSign(Map<String, String> params);

    /**
     * 查询支付宝交易状态（alipay.trade.query）
     *
     * @param outTradeNo 商户订单号
     * @return 交易查询结果（success=false 时携带错误码/错误信息）
     */
    AlipayTradeQueryResult queryTrade(String outTradeNo);

    /**
     * 查询支付宝交易状态（alipay.trade.query），按 app_id 精确定位配置。
     * 用于异步通知的二次查单确认，避免多配置共存时按权重随机选错配置。
     *
     * @param outTradeNo 商户订单号
     * @param appId      支付应用 app_id；为空时按启用配置权重选取
     * @return 交易查询结果（success=false 时携带错误码/错误信息）
     */
    AlipayTradeQueryResult queryTrade(String outTradeNo, String appId);

    /**
     * 关闭未支付的支付宝交易（alipay.trade.cancel）
     *
     * @param outTradeNo 商户订单号
     * @return 关闭结果
     */
    AlipayTradeCloseResult closeTrade(String outTradeNo);

    /**
     * 退款（alipay.trade.refund），支持全额/部分退款
     *
     * @param outTradeNo   商户订单号
     * @param refundAmount 退款金额（元）
     * @param reason       退款原因（可选）
     * @return 退款结果
     */
    AlipayTradeRefundResult refundTrade(String outTradeNo, BigDecimal refundAmount, String reason);
}
