package com.payment.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.payment.platform.common.BusinessException;
import com.payment.platform.common.utils.AmountUtils;
import com.payment.platform.common.utils.CodeGenerator;
import com.payment.platform.dto.alipay.AlipayTradeCloseResult;
import com.payment.platform.dto.alipay.AlipayTradeQueryResult;
import com.payment.platform.dto.alipay.AlipayTradeRefundResult;
import com.payment.platform.dto.collection.CloseCollectionOrderRequest;
import com.payment.platform.dto.collection.CloseCollectionOrderResponse;
import com.payment.platform.dto.collection.CreateCollectionOrderRequest;
import com.payment.platform.dto.collection.CreateCollectionOrderResponse;
import com.payment.platform.dto.collection.QueryCollectionOrderRequest;
import com.payment.platform.dto.collection.QueryCollectionOrderResponse;
import com.payment.platform.dto.collection.RefundOrderRequest;
import com.payment.platform.dto.collection.RefundOrderResponse;
import com.payment.platform.entity.CollectionOrder;
import com.payment.platform.enums.CollectionOrderStatusEnum;
import com.payment.platform.mapper.CollectionOrderMapper;
import com.payment.platform.service.AlipayPaymentService;
import com.payment.platform.service.CollectionOrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 智能体收款单业务实现
 * <p>
 * 与 {@link OrderServiceImpl} 的商户订单体系相互独立，纯增量复用支付宝适配能力。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CollectionOrderServiceImpl implements CollectionOrderService {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 默认收款单有效期（分钟） */
    private static final int DEFAULT_EXPIRE_MINUTES = 15;

    private final CollectionOrderMapper collectionOrderMapper;
    private final AlipayPaymentService alipayPaymentService;
    private final RedissonClient redissonClient;

    @Value("${mcp.max-amount-in-cents:0}")
    private long maxAmountInCents;

    @Value("${mcp.base-url:http://localhost:8080}")
    private String baseUrl;

    @Override
    public CreateCollectionOrderResponse create(CreateCollectionOrderRequest req) {
        validate(req);

        String orderId = CodeGenerator.generateCollectionOrderNo();
        String outTradeNo = StringUtils.hasText(req.outTradeNo()) ? req.outTradeNo() : orderId;

        // 幂等：同一 outTradeNo 重复调用返回同一笔，不重复下单
        CollectionOrder existing = findByOutTradeNo(outTradeNo);
        if (existing != null) {
            return toCreateResponse(existing);
        }

        RLock lock = redissonClient.getLock("lock:collection:" + outTradeNo);
        boolean locked = false;
        try {
            locked = lock.tryLock(5, 30, TimeUnit.SECONDS);
            if (!locked) {
                throw new BusinessException("系统繁忙，请稍后重试");
            }
            // 加锁后二次校验
            existing = findByOutTradeNo(outTradeNo);
            if (existing != null) {
                return toCreateResponse(existing);
            }

            String scene = "wap".equalsIgnoreCase(req.scene()) ? "wap" : "precreate";
            BigDecimal yuan = AmountUtils.fenToYuan(req.amount());
            int expireMinutes = req.expireMinutes() == null ? DEFAULT_EXPIRE_MINUTES : req.expireMinutes();

            String qrCode = null;
            String payUrl = null;
            if ("wap".equals(scene)) {
                // WAP 场景返回平台渲染端点，用户访问时再生成支付宝跳转表单
                payUrl = baseUrl + "/api/mcp/pay/" + orderId;
            } else {
                Map<String, String> f2f = alipayPaymentService.buildF2FPay(outTradeNo, yuan, req.subject());
                qrCode = f2f.getOrDefault("qrCode", "");
                if (!StringUtils.hasText(qrCode)) {
                    throw new BusinessException("创建当面付收款单失败：未返回二维码");
                }
            }

            CollectionOrder order = new CollectionOrder();
            order.setOrderId(orderId);
            order.setOutTradeNo(outTradeNo);
            order.setSubject(req.subject());
            order.setAmountInCents(req.amount());
            order.setScene(scene);
            order.setStatus(CollectionOrderStatusEnum.WAIT_BUYER_PAY.getCode());
            order.setQrCode(qrCode);
            order.setPayUrl(payUrl);
            order.setExpireTime(LocalDateTime.now().plusMinutes(expireMinutes));
            collectionOrderMapper.insert(order);

            log.info("智能体收款单创建: orderId={}, outTradeNo={}, scene={}, amount={}分",
                    orderId, outTradeNo, scene, req.amount());
            return toCreateResponse(order);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("系统繁忙，请稍后重试");
        } finally {
            if (locked) {
                lock.unlock();
            }
        }
    }

    @Override
    public QueryCollectionOrderResponse query(QueryCollectionOrderRequest req) {
        CollectionOrder order = findByOutTradeNoOrOrderId(req.outTradeNo(), req.orderId());
        if (order == null) {
            throw new BusinessException(404, "收款单不存在");
        }

        // 以支付宝查询为权威状态；查询失败（网络抖动等）时保留本地状态，便于轮询
        AlipayTradeQueryResult qr = alipayPaymentService.queryTrade(order.getOutTradeNo());
        if (qr.success()) {
            syncStatus(order, qr);
        } else {
            log.warn("收款单查询支付宝失败，返回本地状态: orderId={}, code={}, msg={}",
                    order.getOrderId(), qr.code(), qr.msg());
        }
        return toQueryResponse(order);
    }

    @Override
    public CloseCollectionOrderResponse close(CloseCollectionOrderRequest req) {
        CollectionOrder order = findByOutTradeNoOrOrderId(req.outTradeNo(), req.orderId());
        if (order == null) {
            throw new BusinessException(404, "收款单不存在");
        }
        if (!isClosable(order.getStatus())) {
            throw new BusinessException("仅待支付的收款单可关闭");
        }

        AlipayTradeCloseResult cr = alipayPaymentService.closeTrade(order.getOutTradeNo());
        if (!cr.success()) {
            throw new BusinessException("关闭收款单失败: " + cr.msg());
        }
        order.setStatus(CollectionOrderStatusEnum.TRADE_CLOSED.getCode());
        collectionOrderMapper.updateById(order);
        log.info("智能体收款单关闭: orderId={}, outTradeNo={}", order.getOrderId(), order.getOutTradeNo());
        return new CloseCollectionOrderResponse(order.getOrderId(), order.getOutTradeNo(), order.getStatus());
    }

    @Override
    public RefundOrderResponse refund(RefundOrderRequest req) {
        CollectionOrder order = findByOutTradeNoOrOrderId(req.outTradeNo(), req.orderId());
        if (order == null) {
            throw new BusinessException(404, "收款单不存在");
        }
        if (!CollectionOrderStatusEnum.TRADE_SUCCESS.getCode().equals(order.getStatus())) {
            throw new BusinessException("仅支付成功的收款单可退款");
        }

        long refundCents = req.refundAmount() == null ? order.getAmountInCents() : req.refundAmount();
        if (refundCents <= 0) {
            throw new BusinessException("退款金额不合法");
        }
        if (refundCents > order.getAmountInCents()) {
            throw new BusinessException("退款金额不能超过收款金额");
        }

        AlipayTradeRefundResult rr = alipayPaymentService.refundTrade(
                order.getOutTradeNo(), AmountUtils.fenToYuan(refundCents), req.reason());
        if (!rr.success()) {
            throw new BusinessException("退款失败: " + rr.msg());
        }

        order.setRefundAmountInCents(refundCents);
        order.setRefundReason(req.reason());
        order.setRefundTime(LocalDateTime.now());
        if (refundCents >= order.getAmountInCents()) {
            order.setStatus(CollectionOrderStatusEnum.REFUNDED.getCode());
        }
        collectionOrderMapper.updateById(order);
        log.info("智能体收款单退款: orderId={}, outTradeNo={}, refund={}分",
                order.getOrderId(), order.getOutTradeNo(), refundCents);
        return new RefundOrderResponse(order.getOrderId(), order.getOutTradeNo(), refundCents, order.getStatus());
    }

    // ======================== 私有方法 ========================

    private void validate(CreateCollectionOrderRequest req) {
        if (req.amount() == null || req.amount() < 1) {
            throw new BusinessException("收款金额不能小于 1 分");
        }
        if (!StringUtils.hasText(req.subject())) {
            throw new BusinessException("收款事由不能为空");
        }
        if (maxAmountInCents > 0 && req.amount() > maxAmountInCents) {
            throw new BusinessException("收款金额超过单笔上限");
        }
    }

    private CollectionOrder findByOutTradeNo(String outTradeNo) {
        return collectionOrderMapper.selectOne(new LambdaQueryWrapper<CollectionOrder>()
                .eq(CollectionOrder::getOutTradeNo, outTradeNo)
                .last("LIMIT 1"));
    }

    private CollectionOrder findByOutTradeNoOrOrderId(String outTradeNo, String orderId) {
        if (StringUtils.hasText(outTradeNo)) {
            return findByOutTradeNo(outTradeNo);
        }
        if (StringUtils.hasText(orderId)) {
            return collectionOrderMapper.selectOne(new LambdaQueryWrapper<CollectionOrder>()
                    .eq(CollectionOrder::getOrderId, orderId)
                    .last("LIMIT 1"));
        }
        throw new BusinessException("outTradeNo 与 orderId 至少传一个");
    }

    /** 用支付宝查询结果同步本地状态（幂等） */
    private void syncStatus(CollectionOrder order, AlipayTradeQueryResult qr) {
        String tradeStatus = qr.tradeStatus();
        if (!StringUtils.hasText(tradeStatus)) {
            return;
        }
        boolean changed = false;
        switch (tradeStatus) {
            case "TRADE_SUCCESS", "TRADE_FINISHED" -> {
                if (!tradeStatus.equals(order.getStatus())) {
                    order.setStatus(tradeStatus);
                    changed = true;
                }
                if (StringUtils.hasText(qr.tradeNo())) {
                    order.setAlipayTradeNo(qr.tradeNo());
                    changed = true;
                }
                if (StringUtils.hasText(qr.buyerUserId()) && !StringUtils.hasText(order.getBuyerId())) {
                    order.setBuyerId(maskBuyerId(qr.buyerUserId()));
                    changed = true;
                }
                if (StringUtils.hasText(qr.gmtPayment()) && order.getGmtPayment() == null) {
                    order.setGmtPayment(parseGmt(qr.gmtPayment()));
                    changed = true;
                }
            }
            case "TRADE_CLOSED" -> {
                if (!CollectionOrderStatusEnum.TRADE_CLOSED.getCode().equals(order.getStatus())) {
                    order.setStatus(CollectionOrderStatusEnum.TRADE_CLOSED.getCode());
                    changed = true;
                }
            }
            default -> {
                // WAIT_BUYER_PAY 等：保持本地状态
            }
        }
        if (changed) {
            collectionOrderMapper.updateById(order);
        }
    }

    private boolean isClosable(String status) {
        return CollectionOrderStatusEnum.CREATED.getCode().equals(status)
                || CollectionOrderStatusEnum.WAIT_BUYER_PAY.getCode().equals(status);
    }

    private boolean isPaid(String status) {
        return CollectionOrderStatusEnum.TRADE_SUCCESS.getCode().equals(status)
                || CollectionOrderStatusEnum.TRADE_FINISHED.getCode().equals(status)
                || CollectionOrderStatusEnum.REFUNDED.getCode().equals(status);
    }

    /** 付款人支付宝用户号脱敏：保留前 3 后 3 */
    private String maskBuyerId(String buyerUserId) {
        if (!StringUtils.hasText(buyerUserId)) {
            return "";
        }
        if (buyerUserId.length() <= 6) {
            return "***";
        }
        return buyerUserId.substring(0, 3) + "****" + buyerUserId.substring(buyerUserId.length() - 3);
    }

    private LocalDateTime parseGmt(String gmt) {
        try {
            return LocalDateTime.parse(gmt, DATE_TIME);
        } catch (Exception e) {
            log.warn("支付时间解析失败: {}", gmt);
            return null;
        }
    }

    private String format(LocalDateTime time) {
        return time == null ? null : time.format(DATE_TIME);
    }

    private CreateCollectionOrderResponse toCreateResponse(CollectionOrder order) {
        return new CreateCollectionOrderResponse(
                order.getOrderId(),
                order.getOutTradeNo(),
                order.getQrCode(),
                order.getPayUrl(),
                order.getStatus(),
                format(order.getExpireTime()));
    }

    private QueryCollectionOrderResponse toQueryResponse(CollectionOrder order) {
        return new QueryCollectionOrderResponse(
                order.getOutTradeNo(),
                order.getStatus(),
                order.getAmountInCents(),
                isPaid(order.getStatus()) ? order.getAmountInCents() : 0L,
                order.getBuyerId(),
                format(order.getGmtPayment()),
                order.getAlipayTradeNo());
    }
}
