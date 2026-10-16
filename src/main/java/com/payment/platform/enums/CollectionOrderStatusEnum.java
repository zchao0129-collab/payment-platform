package com.payment.platform.enums;

import lombok.Getter;

/**
 * 智能体收款单状态机
 */
@Getter
public enum CollectionOrderStatusEnum {

    /** 已创建（尚未向支付宝下单） */
    CREATED("CREATED", "已创建"),

    /** 待支付 */
    WAIT_BUYER_PAY("WAIT_BUYER_PAY", "待支付"),

    /** 支付成功（可退款） */
    TRADE_SUCCESS("TRADE_SUCCESS", "支付成功"),

    /** 交易完成（不可退款） */
    TRADE_FINISHED("TRADE_FINISHED", "交易完成"),

    /** 交易关闭 */
    TRADE_CLOSED("TRADE_CLOSED", "已关闭"),

    /** 已退款 */
    REFUNDED("REFUNDED", "已退款");

    private final String code;
    private final String desc;

    CollectionOrderStatusEnum(String code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
