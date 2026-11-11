package com.payment.platform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.payment.platform.common.BusinessException;
import com.payment.platform.common.utils.AmountUtils;
import com.payment.platform.entity.CollectionOrder;
import com.payment.platform.mapper.CollectionOrderMapper;
import com.payment.platform.service.AlipayPaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 智能体收款单 WAP 渲染端点
 * <p>
 * scene=wap 的收款单返回平台跳转链接，用户访问此链接时再生成支付宝手机网站支付表单。
 */
@Slf4j
@RestController
@RequestMapping("/api/mcp/pay")
@RequiredArgsConstructor
public class McpPayController {

    private final CollectionOrderMapper collectionOrderMapper;
    private final AlipayPaymentService alipayPaymentService;

    @GetMapping(value = "/{orderId}", produces = MediaType.TEXT_HTML_VALUE)
    public String pay(@PathVariable String orderId) {
        CollectionOrder order = collectionOrderMapper.selectOne(
                new LambdaQueryWrapper<CollectionOrder>()
                        .eq(CollectionOrder::getOrderId, orderId)
                        .last("LIMIT 1"));
        if (order == null) {
            throw new BusinessException(404, "收款单不存在");
        }
        Map<String, String> wap = alipayPaymentService.buildWapPay(
                order.getOutTradeNo(), AmountUtils.fenToYuan(order.getAmountInCents()), order.getSubject(), null);
        String form = wap.getOrDefault("alipayForm", "");
        if (!StringUtils.hasText(form)) {
            throw new BusinessException("生成支付表单失败，请稍后重试");
        }
        return form;
    }
}
