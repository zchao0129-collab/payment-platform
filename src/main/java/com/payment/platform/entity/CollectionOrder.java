package com.payment.platform.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 智能体收款单（支付宝 MCP Server）
 * <p>
 * 面向单个运营方支付宝账号的收款单，与 {@link Order}（商户订单）相互独立。
 * 状态机：CREATED → WAIT_BUYER_PAY → TRADE_SUCCESS / TRADE_CLOSED → REFUNDED。
 */
@Data
@TableName("t_collection_order")
public class CollectionOrder {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 中台收款单号（对外 orderId） */
    private String orderId;

    /** 商户订单号（幂等键，唯一；不传则服务端自动生成） */
    private String outTradeNo;

    /** 收款事由/商品标题，展示在支付宝付款页 */
    private String subject;

    /** 收款金额（分），避免浮点误差 */
    private Long amountInCents;

    /** 支付场景: precreate-当面付扫码, wap-手机网站跳转 */
    private String scene;

    /** 状态: CREATED/WAIT_BUYER_PAY/TRADE_SUCCESS/TRADE_FINISHED/TRADE_CLOSED/REFUNDED */
    private String status;

    /** 当面付二维码串（scene=precreate） */
    private String qrCode;

    /** 手机网站支付跳转链接（scene=wap，指向平台渲染端点） */
    private String payUrl;

    /** 支付宝交易号 */
    private String alipayTradeNo;

    /** 付款人支付宝用户号（脱敏） */
    private String buyerId;

    /** 支付时间 */
    private LocalDateTime gmtPayment;

    /** 收款单过期时间 */
    private LocalDateTime expireTime;

    /** 退款金额（分） */
    private Long refundAmountInCents;

    /** 退款原因 */
    private String refundReason;

    /** 退款时间 */
    private LocalDateTime refundTime;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.UPDATE)
    private LocalDateTime updatedAt;
}
