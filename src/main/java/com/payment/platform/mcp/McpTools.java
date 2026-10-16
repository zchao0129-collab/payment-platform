package com.payment.platform.mcp;

import com.payment.platform.common.BusinessException;
import com.payment.platform.dto.collection.CloseCollectionOrderRequest;
import com.payment.platform.dto.collection.CloseCollectionOrderResponse;
import com.payment.platform.dto.collection.CreateCollectionOrderRequest;
import com.payment.platform.dto.collection.CreateCollectionOrderResponse;
import com.payment.platform.dto.collection.GenerateQrCodeResponse;
import com.payment.platform.dto.collection.QueryCollectionOrderRequest;
import com.payment.platform.dto.collection.QueryCollectionOrderResponse;
import com.payment.platform.dto.collection.RefundOrderRequest;
import com.payment.platform.dto.collection.RefundOrderResponse;
import com.payment.platform.service.CollectionOrderService;
import com.payment.platform.service.QrCodeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Map;

/**
 * MCP 工具业务处理器（SDK 无关）
 * <p>
 * 只做入参解析 + 委托业务服务，不依赖任何 MCP SDK 类型，
 * 便于与协议层（{@link McpServerConfig}）解耦。
 */
@Component
@RequiredArgsConstructor
public class McpTools {

    private final CollectionOrderService collectionOrderService;
    private final QrCodeService qrCodeService;

    /** 创建收款单（当面付扫码 / 手机网站跳转） */
    public CreateCollectionOrderResponse createCollectionOrder(Map<String, Object> args) {
        return collectionOrderService.create(new CreateCollectionOrderRequest(
                longVal(args, "amount"),
                str(args, "subject"),
                str(args, "outTradeNo"),
                intVal(args, "expireMinutes"),
                str(args, "scene"),
                str(args, "notifyUrl")));
    }

    /** 查询收款单支付状态 */
    public QueryCollectionOrderResponse queryCollectionOrder(Map<String, Object> args) {
        return collectionOrderService.query(new QueryCollectionOrderRequest(
                str(args, "outTradeNo"), str(args, "orderId")));
    }

    /** 关闭未支付的收款单 */
    public CloseCollectionOrderResponse closeCollectionOrder(Map<String, Object> args) {
        return collectionOrderService.close(new CloseCollectionOrderRequest(
                str(args, "outTradeNo"), str(args, "orderId")));
    }

    /** 退款（全额/部分） */
    public RefundOrderResponse refundOrder(Map<String, Object> args) {
        return collectionOrderService.refund(new RefundOrderRequest(
                str(args, "outTradeNo"), str(args, "orderId"),
                longVal(args, "refundAmount"), str(args, "reason")));
    }

    /** 生成二维码图片（data:image/png;base64,...） */
    public GenerateQrCodeResponse generateQrCode(Map<String, Object> args) {
        String content = str(args, "content");
        if (!StringUtils.hasText(content)) {
            throw new BusinessException("二维码内容不能为空");
        }
        return new GenerateQrCodeResponse(qrCodeService.encodeToDataUri(content));
    }

    // ======================== 入参解析 ========================

    private static String str(Map<String, Object> args, String key) {
        Object v = args.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static Long longVal(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (NumberFormatException e) {
            throw new BusinessException("参数 " + key + " 必须为整数（分）");
        }
    }

    private static Integer intVal(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(v));
        } catch (NumberFormatException e) {
            throw new BusinessException("参数 " + key + " 必须为整数");
        }
    }
}
