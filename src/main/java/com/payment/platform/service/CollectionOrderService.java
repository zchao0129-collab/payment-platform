package com.payment.platform.service;

import com.payment.platform.dto.collection.CloseCollectionOrderRequest;
import com.payment.platform.dto.collection.CloseCollectionOrderResponse;
import com.payment.platform.dto.collection.CreateCollectionOrderRequest;
import com.payment.platform.dto.collection.CreateCollectionOrderResponse;
import com.payment.platform.dto.collection.QueryCollectionOrderRequest;
import com.payment.platform.dto.collection.QueryCollectionOrderResponse;
import com.payment.platform.dto.collection.RefundOrderRequest;
import com.payment.platform.dto.collection.RefundOrderResponse;

/**
 * 智能体收款单业务服务
 * <p>
 * 面向单个运营方支付宝账号的收款单，金额以「分」为单位，幂等键为 outTradeNo。
 */
public interface CollectionOrderService {

    /** 创建收款单（当面付扫码 / 手机网站跳转） */
    CreateCollectionOrderResponse create(CreateCollectionOrderRequest req);

    /** 查询收款单支付状态（以支付宝查询为权威状态） */
    QueryCollectionOrderResponse query(QueryCollectionOrderRequest req);

    /** 关闭未支付的收款单 */
    CloseCollectionOrderResponse close(CloseCollectionOrderRequest req);

    /** 退款（全额/部分） */
    RefundOrderResponse refund(RefundOrderRequest req);
}
