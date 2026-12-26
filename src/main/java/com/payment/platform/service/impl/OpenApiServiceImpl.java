package com.payment.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.payment.platform.cache.MerchantCache;
import com.payment.platform.common.BusinessException;
import com.payment.platform.dto.req.OpenOrderCreateReq;
import com.payment.platform.dto.req.OpenOrderQueryReq;
import com.payment.platform.entity.Merchant;
import com.payment.platform.entity.Order;
import com.payment.platform.entity.OrderAmountConfig;
import com.payment.platform.enums.AlipayTradeTypeEnum;
import com.payment.platform.enums.OrderStatusEnum;
import com.payment.platform.mapper.OrderMapper;
import com.payment.platform.service.AlipayPaymentService;
import com.payment.platform.service.OpenApiService;
import com.payment.platform.service.OrderAmountConfigService;
import com.payment.platform.service.OrderService;
import com.payment.platform.service.WechatPaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 开放API服务实现
 * <p>
 * 验签由 {@link com.payment.platform.security.ApiSignFilter} 统一完成，
 * 本类只处理业务逻辑。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OpenApiServiceImpl implements OpenApiService {

    private final MerchantCache merchantCache;
    private final OrderMapper orderMapper;
    private final OrderService orderService;
    private final AlipayPaymentService alipayPaymentService;
    private final WechatPaymentService wechatPaymentService;
    private final OrderAmountConfigService orderAmountConfigService;

    @Value("${app.open-api-base-url}")
    private String openApiBaseUrl;

    @Value("${app.cashier-base-url}")
    private String cashierBaseUrl;

    @Override
    public Map<String, Object> createOrder(OpenOrderCreateReq req) {
        Merchant merchant = merchantCache.getByNo(req.getAppId());
        if (merchant == null || merchant.getStatus() == null || merchant.getStatus() != 1) {
            throw new BusinessException("商户不可用");
        }

        String productName = StringUtils.hasText(req.getProductName()) ? req.getProductName() : "扫码支付";
        // 开放API下单金额浮动：加载配置一次，按「判定主从」判断是否需要浮动，需要时再做上下浮动
        BigDecimal amount = new BigDecimal(req.getAmount());
        OrderAmountConfig amountConfig = orderAmountConfigService.get();
        if (orderAmountConfigService.shouldFloat(amountConfig, merchant, req.getReturnUrl(), req.getNotifyUrl())) {
            amount = orderAmountConfigService.applyFloat(amountConfig, amount);
        }
        String payChannel = StringUtils.hasText(req.getPayChannel()) ? req.getPayChannel().toUpperCase() : "ALIPAY";
        String tradeType = StringUtils.hasText(req.getTradeType()) ? req.getTradeType().toUpperCase() : "WAP";

        // 订单落库（独立事务，立即提交）；支付参数（含 F2F 二维码）统一延迟到打开支付链接时再生成
        Order order = orderService.createOpenOrder(merchant, productName, amount, req.getRemark(),
                payChannel, tradeType, req.getNotifyUrl(), req.getReturnUrl(), req.getMerchantOrderNo());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderNo", order.getOrderNo());
        result.put("amount", order.getOrderAmount().toString());
        result.put("payChannel", payChannel);
        result.put("tradeType", tradeType);
        // 统一返回平台支付链接：WAP / F2F / 微信 H5 均在此链接打开时再按需生成支付参数，
        // 当面付不再于下单时直接返回二维码，保证各交易类型走完同一套业务流程
        result.put("payUrl", openApiBaseUrl + "/api/open/pay/" + order.getOrderNo());
        log.info("开放API创建订单: appId={}, orderNo={}, channel={}, tradeType={}, amount={}",
                req.getAppId(), order.getOrderNo(), payChannel, tradeType, order.getOrderAmount());
        return result;
    }

    @Override
    public Map<String, Object> queryOrder(OpenOrderQueryReq req) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<Order>()
                .eq(Order::getMerchantNo, req.getAppId());
        if (StringUtils.hasText(req.getOrderNo())) {
            wrapper.eq(Order::getOrderNo, req.getOrderNo());
        } else if (StringUtils.hasText(req.getMerchantOrderNo())) {
            wrapper.eq(Order::getMerchantOrderNo, req.getMerchantOrderNo());
        } else {
            throw new BusinessException("orderNo 与 merchantOrderNo 至少传一个");
        }
        Order order = orderMapper.selectOne(wrapper.last("LIMIT 1"));
        if (order == null) {
            throw new BusinessException(404, "订单不存在");
        }
        if (!req.getAppId().equals(order.getMerchantNo())) {
            throw new BusinessException(403, "无权查询该订单");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderNo", order.getOrderNo());
        result.put("merchantOrderNo", order.getMerchantOrderNo());
        result.put("orderStatus", order.getOrderStatus());
        result.put("orderAmount", order.getOrderAmount().toString());
        result.put("payChannel", order.getPayChannel());
        result.put("channelTradeNo", order.getChannelTradeNo());
        result.put("payTime", order.getPayTime());
        return result;
    }

    @Override
    public Map<String, String> pay(String orderNo, String clientIp) {
        Order order = orderService.getByOrderNo(orderNo);
        if (order == null) {
            throw new BusinessException(404, "订单不存在");
        }
        if (order.getOrderStatus() == null || order.getOrderStatus() != OrderStatusEnum.NEW.getCode()) {
            throw new BusinessException("订单已支付或已失效");
        }
        String returnUrl = openApiBaseUrl + "/api/open/redirect/" + orderNo;
        Map<String, String> result = new HashMap<>();
        result.put("orderNo", order.getOrderNo());
        result.put("amount", order.getOrderAmount() == null ? "" : order.getOrderAmount().toPlainString());
        result.put("productName", order.getProductName() == null ? "" : order.getProductName());
        result.put("payChannel", order.getPayChannel());
        result.put("tradeType", order.getTradeType());
        if ("WECHAT".equalsIgnoreCase(order.getPayChannel())) {
            Map<String, String> h5 = wechatPaymentService.buildH5Pay(
                    orderNo, order.getOrderAmount(), order.getProductName(), clientIp, returnUrl);
            result.put("mwebUrl", h5.get("mwebUrl"));
        } else if (AlipayTradeTypeEnum.isF2F(order.getTradeType())) {
            // 支付宝当面付：打开支付链接时按需预下单，返回二维码内容供顾客扫码
            Map<String, String> f2f = alipayPaymentService.buildF2FPay(
                    orderNo, order.getOrderAmount(), order.getProductName());
            String qrCode = f2f.getOrDefault("qrCode", "");
            if (!StringUtils.hasText(qrCode)) {
                throw new BusinessException("生成当面付二维码失败，请稍后重试");
            }
            result.put("qrCode", qrCode);
        } else {
            // 支付宝：手机网站支付（WAP）。电脑端打开时由控制器渲染「扫码跳转支付」二维码收银台
            Map<String, String> alipay = alipayPaymentService.buildWapPay(
                    orderNo, order.getOrderAmount(), order.getProductName(), returnUrl);
            result.put("alipayForm", alipay.getOrDefault("alipayForm", ""));
        }
        return result;
    }

    @Override
    public String getReturnUrl(String orderNo) {
        Order order = orderService.getByOrderNo(orderNo);
        if (order != null && StringUtils.hasText(order.getReturnUrl())) {
            return order.getReturnUrl();
        }
        return cashierBaseUrl + "/app/pay-result?orderNo=" + orderNo;
    }
}
