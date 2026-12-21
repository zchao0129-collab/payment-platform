package com.payment.platform.service.impl;

import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.CertAlipayRequest;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.domain.AlipayTradeWapPayModel;
import com.alipay.api.domain.AlipayTradePrecreateModel;
import com.alipay.api.domain.AlipayTradeQueryModel;
import com.alipay.api.domain.AlipayTradeCancelModel;
import com.alipay.api.domain.AlipayTradeRefundModel;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.request.AlipayTradeWapPayRequest;
import com.alipay.api.request.AlipayTradePrecreateRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.request.AlipayTradeCancelRequest;
import com.alipay.api.request.AlipayTradeRefundRequest;
import com.alipay.api.response.AlipayTradeWapPayResponse;
import com.alipay.api.response.AlipayTradePrecreateResponse;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.alipay.api.response.AlipayTradeCancelResponse;
import com.alipay.api.response.AlipayTradeRefundResponse;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.payment.platform.common.BusinessException;
import com.payment.platform.dto.alipay.AlipayTradeCloseResult;
import com.payment.platform.dto.alipay.AlipayTradeQueryResult;
import com.payment.platform.dto.alipay.AlipayTradeRefundResult;
import com.payment.platform.enums.AlipayTradeTypeEnum;
import com.payment.platform.entity.AlipayConfig;
import com.payment.platform.mapper.AlipayConfigMapper;
import com.payment.platform.service.AlipayPaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Service
@RequiredArgsConstructor
public class AlipayPaymentServiceImpl implements AlipayPaymentService {

    private final AlipayConfigMapper alipayConfigMapper;

    @Value("${alipay.gateway}")
    private String gateway;

    @Value("${alipay.notify-base-url}")
    private String notifyBaseUrl;

    @Value("${alipay.sign-type:RSA2}")
    private String signType;

    @Value("${file.upload-path}")
    private String uploadPath;

    /** 配置类型: 证书 */
    private static final int TYPE_CERT = 1;

    /** 配置类型: 秘钥 */
    private static final int TYPE_KEY = 2;

    /** 数据格式 */
    private static final String FORMAT = "json";

    /** 字符编码 */
    private static final String CHARSET = "UTF-8";

    // ======================== 对外接口 ========================

    @Override
    public Map<String, String> buildWapPay(String orderNo, BigDecimal amount, String productName, String returnUrl) {
        return buildWapPay(orderNo, amount, productName, returnUrl, null);
    }

    @Override
    public Map<String, String> buildWapPay(String orderNo, BigDecimal amount, String productName, String returnUrl, Long configId) {
        // 1. 获取支付宝配置：指定 configId 时精确使用，否则按启用配置权重选取
        AlipayConfig cfg = configId != null
                ? getConfigById(configId)
                : getEnabledConfig(AlipayTradeTypeEnum.WAP.getCode());
        if (cfg == null) {
            log.warn("没有启用的支付宝配置，无法创建支付订单");
            return Map.of("orderNo", orderNo, "alipayForm", "");
        }

        // 2. 根据配置类型创建对应的支付宝客户端
        AlipayClient alipayClient = createAlipayClient(cfg);

        // 3. 构建 WAP 支付请求：商品名称拼接在配置 subject 之后
        String subject = cfg.getSubject();
        subject = StringUtils.hasText(subject) ? subject : "用户充值";
        if (StringUtils.hasText(productName)) {
            subject = subject + productName;
        }
        AlipayTradeWapPayModel model = new AlipayTradeWapPayModel();
        model.setOutTradeNo(orderNo);
        model.setTotalAmount(amount.toString());
        model.setSubject(subject);
        model.setProductCode("QUICK_WAP_WAY");
        if (StringUtils.hasText(returnUrl)) {
            model.setQuitUrl(returnUrl);
        }

        AlipayTradeWapPayRequest request = new AlipayTradeWapPayRequest();
        request.setBizModel(model);
        request.setNotifyUrl(notifyBaseUrl + "/api/alipay/notify");
        request.setReturnUrl(returnUrl);

        // 4. 调用 pageExecute 生成自动提交的 HTML 表单
        try {
            AlipayTradeWapPayResponse response = alipayClient.pageExecute(request);
            if (!response.isSuccess()) {
                log.error("支付宝 WAP 支付请求失败: code={}, msg={}, subMsg={}",
                        response.getCode(), response.getMsg(), response.getSubMsg());
                throw new BusinessException("创建支付宝支付订单失败: " + response.getMsg());
            }
            String form = response.getBody();
            log.info("支付宝 WAP 支付表单生成成功: orderNo={}, formLength={}",
                    orderNo, form != null ? form.length() : 0);
            return Map.of("orderNo", orderNo, "alipayForm", form != null ? form : "");
        } catch (AlipayApiException e) {
            log.error("调用支付宝 WAP 支付异常: orderNo={}", orderNo, e);
            throw new BusinessException("创建支付宝支付订单失败: " + e.getErrMsg());
        }
    }

    @Override
    public Map<String, String> buildF2FPay(String orderNo, BigDecimal amount, String productName) {
        return buildF2FPay(orderNo, amount, productName, null);
    }

    @Override
    public Map<String, String> buildF2FPay(String orderNo, BigDecimal amount, String productName, Long configId) {
        // 1. 获取支付宝配置：指定 configId 时精确使用，否则按启用配置权重选取
        AlipayConfig cfg = configId != null
                ? getConfigById(configId)
                : getEnabledConfig(AlipayTradeTypeEnum.F2F.getCode());
        if (cfg == null) {
            log.warn("没有启用的支付宝配置，无法创建当面付订单");
            return Map.of("orderNo", orderNo, "qrCode", "");
        }

        // 2. 根据配置类型创建对应的支付宝客户端
        AlipayClient alipayClient = createAlipayClient(cfg);

        // 3. 构建当面付预下单请求：商品名称拼接在配置 subject 之后
        String subject = cfg.getSubject();
        subject = StringUtils.hasText(subject) ? subject : "用户充值";
        if (StringUtils.hasText(productName)) {
            subject = subject + productName;
        }
        AlipayTradePrecreateModel model = new AlipayTradePrecreateModel();
        model.setOutTradeNo(orderNo);
        model.setTotalAmount(amount.toString());
        model.setSubject(subject);

        AlipayTradePrecreateRequest request = new AlipayTradePrecreateRequest();
        request.setBizModel(model);
        // 当面付与 WAP 共用同一异步通知地址
        request.setNotifyUrl(notifyBaseUrl + "/api/alipay/notify");

        // 4. 调用 execute 获取二维码内容（注意：当面付用 execute，不是 pageExecute）
        try {
            AlipayTradePrecreateResponse response = alipayClient.execute(request);
            if (!response.isSuccess()) {
                log.error("支付宝当面付预下单失败: code={}, msg={}, subMsg={}",
                        response.getCode(), response.getMsg(), response.getSubMsg());
                throw new BusinessException("创建当面付订单失败: " + response.getMsg());
            }
            String qrCode = response.getQrCode();
            log.info("支付宝当面付预下单成功: orderNo={}, qrCode={}", orderNo, qrCode);
            return Map.of("orderNo", orderNo, "qrCode", qrCode != null ? qrCode : "");
        } catch (AlipayApiException e) {
            log.error("调用支付宝当面付预下单异常: orderNo={}", orderNo, e);
            throw new BusinessException("创建当面付订单失败: " + e.getErrMsg());
        }
    }

    @Override
    public String resolveTradeType() {
        AlipayConfig cfg = getEnabledConfig();
        if (cfg == null) {
            return null;
        }
        String t = cfg.getTradeType();
        return StringUtils.hasText(t) ? t : AlipayTradeTypeEnum.WAP.getCode();
    }

    @Override
    public boolean verifyNotifySign(Map<String, String> params) {
        // 回调参数里的 app_id 是发起支付的那个支付宝应用，据此精确定位到对应配置。
        // 不能再用 getEnabledConfig() 按权重随机选——多配置共存时随机选会验签失败/异常。
        String appId = params.get("app_id");
        if (!StringUtils.hasText(appId)) {
            log.error("验签失败: 回调参数缺少 app_id, params={}", params);
            return false;
        }
        AlipayConfig cfg = getEnabledConfigByAppId(appId);
        if (cfg == null) {
            log.error("验签失败: 未找到 app_id={} 对应的启用配置", appId);
            return false;
        }
        return verifySign(cfg, params);
    }

    /** 用指定配置对回调参数验签 */
    private boolean verifySign(AlipayConfig cfg, Map<String, String> params) {
        try {
            if (cfg.getConfigType() != null && cfg.getConfigType() == TYPE_CERT) {
                // 证书模式验签：需「支付宝公钥证书」内容（此前误传根证书，导致验签异常）
                log.info("创建支付宝客户端 [证书模式]: appId={}", cfg.getAppId());
                String alipayPublicCert = uploadPath+"/"+cfg.getPublicCertPath();
                log.info("创建支付宝客户端 [证书模式]: alipayPublicCert={}", alipayPublicCert);
                return AlipaySignature.certVerifyV1(params, alipayPublicCert, CHARSET, signType);
            } else {
                // 秘钥模式验签：用「支付宝公钥」
                log.info("创建支付宝客户端 [秘钥模式验签]: appId={}", cfg.getAppId());
                return AlipaySignature.rsaCheckV1(params, cfg.getAlipayPublicKey(), CHARSET, signType);
            }
        } catch (Exception e) {
            log.error("验签异常: configId={}, appId={}, configType={}, cause={}",
                    cfg.getId(), cfg.getAppId(), cfg.getConfigType(), e.getMessage(), e);
            return false;
        }
    }

    /** 按 app_id 精确查找启用的支付宝配置 */
    private AlipayConfig getEnabledConfigByAppId(String appId) {
        List<AlipayConfig> configs = alipayConfigMapper.selectList(
                new LambdaQueryWrapper<AlipayConfig>()
                        .eq(AlipayConfig::getAppId, appId)
                        .eq(AlipayConfig::getStatus, 1));
        return configs.isEmpty() ? null : configs.get(0);
    }

    @Override
    public boolean verifyReturnSign(Map<String, String> params) {
        return verifyNotifySign(params);
    }

    // ======================== 查询 / 关闭 / 退款（智能体收款单复用） ========================

    @Override
    public AlipayTradeQueryResult queryTrade(String outTradeNo) {
        return queryTrade(getEnabledConfig(), outTradeNo);
    }

    @Override
    public AlipayTradeQueryResult queryTrade(String outTradeNo, String appId) {
        AlipayConfig cfg = StringUtils.hasText(appId)
                ? getEnabledConfigByAppId(appId)
                : getEnabledConfig();
        return queryTrade(cfg, outTradeNo);
    }

    /** 用指定配置执行 alipay.trade.query */
    private AlipayTradeQueryResult queryTrade(AlipayConfig cfg, String outTradeNo) {
        if (cfg == null) {
            log.warn("没有启用的支付宝配置，无法查询交易: outTradeNo={}", outTradeNo);
            return AlipayTradeQueryResult.error("NO_CONFIG", "没有启用的支付宝配置");
        }
        AlipayClient client = createAlipayClient(cfg);

        AlipayTradeQueryRequest request = new AlipayTradeQueryRequest();
        AlipayTradeQueryModel model = new AlipayTradeQueryModel();
        model.setOutTradeNo(outTradeNo);
        request.setBizModel(model);

        try {
            AlipayTradeQueryResponse response = client.execute(request);
            if (!response.isSuccess()) {
                log.error("支付宝交易查询失败: outTradeNo={}, code={}, msg={}, subMsg={}",
                        outTradeNo, response.getCode(), response.getMsg(), response.getSubMsg());
                return AlipayTradeQueryResult.error(response.getCode(),
                        StringUtils.hasText(response.getSubMsg()) ? response.getSubMsg() : response.getMsg());
            }
            return new AlipayTradeQueryResult(
                    true, response.getCode(), response.getMsg(),
                    response.getTradeStatus(), response.getTradeNo(),
                    response.getBuyerUserId(), formatPayDate(response.getSendPayDate()),
                    response.getTotalAmount(), response.getBuyerPayAmount());
        } catch (AlipayApiException e) {
            log.error("调用支付宝交易查询异常: outTradeNo={}", outTradeNo, e);
            return AlipayTradeQueryResult.error("ALIPAY_EXCEPTION", e.getErrMsg());
        }
    }

    @Override
    public AlipayTradeCloseResult closeTrade(String outTradeNo) {
        AlipayConfig cfg = getEnabledConfig();
        if (cfg == null) {
            log.warn("没有启用的支付宝配置，无法关闭交易: outTradeNo={}", outTradeNo);
            return AlipayTradeCloseResult.error("NO_CONFIG", "没有启用的支付宝配置");
        }
        AlipayClient client = createAlipayClient(cfg);

        AlipayTradeCancelRequest request = new AlipayTradeCancelRequest();
        AlipayTradeCancelModel model = new AlipayTradeCancelModel();
        model.setOutTradeNo(outTradeNo);
        request.setBizModel(model);

        try {
            AlipayTradeCancelResponse response = client.execute(request);
            if (!response.isSuccess()) {
                log.error("支付宝交易关闭失败: outTradeNo={}, code={}, msg={}, subMsg={}",
                        outTradeNo, response.getCode(), response.getMsg(), response.getSubMsg());
                return AlipayTradeCloseResult.error(response.getCode(),
                        StringUtils.hasText(response.getSubMsg()) ? response.getSubMsg() : response.getMsg());
            }
            return new AlipayTradeCloseResult(true, response.getCode(), response.getMsg(),
                    response.getAction(), response.getRetryFlag());
        } catch (AlipayApiException e) {
            log.error("调用支付宝交易关闭异常: outTradeNo={}", outTradeNo, e);
            return AlipayTradeCloseResult.error("ALIPAY_EXCEPTION", e.getErrMsg());
        }
    }

    @Override
    public AlipayTradeRefundResult refundTrade(String outTradeNo, BigDecimal refundAmount, String reason) {
        AlipayConfig cfg = getEnabledConfig();
        if (cfg == null) {
            log.warn("没有启用的支付宝配置，无法退款: outTradeNo={}", outTradeNo);
            return AlipayTradeRefundResult.error("NO_CONFIG", "没有启用的支付宝配置");
        }
        AlipayClient client = createAlipayClient(cfg);

        AlipayTradeRefundRequest request = new AlipayTradeRefundRequest();
        AlipayTradeRefundModel model = new AlipayTradeRefundModel();
        model.setOutTradeNo(outTradeNo);
        model.setRefundAmount(refundAmount.toString());
        if (StringUtils.hasText(reason)) {
            model.setRefundReason(reason);
        }
        request.setBizModel(model);

        try {
            AlipayTradeRefundResponse response = client.execute(request);
            if (!response.isSuccess()) {
                log.error("支付宝退款失败: outTradeNo={}, code={}, msg={}, subMsg={}",
                        outTradeNo, response.getCode(), response.getMsg(), response.getSubMsg());
                return AlipayTradeRefundResult.error(response.getCode(),
                        StringUtils.hasText(response.getSubMsg()) ? response.getSubMsg() : response.getMsg());
            }
            return new AlipayTradeRefundResult(true, response.getCode(), response.getMsg(),
                    response.getFundChange(), response.getRefundFee(), response.getTradeNo());
        } catch (AlipayApiException e) {
            log.error("调用支付宝退款异常: outTradeNo={}", outTradeNo, e);
            return AlipayTradeRefundResult.error("ALIPAY_EXCEPTION", e.getErrMsg());
        }
    }

    /** 支付宝返回的支付时间为 Date，格式化为 "yyyy-MM-dd HH:mm:ss" 字符串 */
    private static String formatPayDate(Date date) {
        return date == null ? null : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(date);
    }

    // ======================== 支付宝客户端创建 ========================

    /**
     * 根据配置类型创建对应的 AlipayClient
     *
     * @param cfg 启用的支付宝配置
     * @return 密钥模式或证书模式的客户端
     */
    private AlipayClient createAlipayClient(AlipayConfig cfg) {
        if (cfg.getConfigType() != null && cfg.getConfigType() == TYPE_CERT) {
            return createCertClient(cfg);
        }
        return createKeyClient(cfg);
    }

    /**
     * 创建密钥模式客户端
     */
    private AlipayClient createKeyClient(AlipayConfig cfg) {
        log.info("创建支付宝客户端 [密钥模式]: appId={}", cfg.getAppId());
        return new DefaultAlipayClient(
                gateway,
                cfg.getAppId(),
                cfg.getPrivateKey(),
                FORMAT,
                CHARSET,
                cfg.getAlipayPublicKey(),
                signType
        );
    }

    /**
     * 创建证书模式客户端
     */
    private AlipayClient createCertClient(AlipayConfig cfg) {
        log.info("创建支付宝客户端 [证书模式]: appId={}", cfg.getAppId());

        // 读取证书文件内容
        String appCertContent = readCertContent(cfg.getAppCertPath());
        String alipayPublicCertContent = readCertContent(cfg.getPublicCertPath());
        String rootCertContent = readCertContent(cfg.getRootCertPath());

        CertAlipayRequest certRequest = new CertAlipayRequest();
        certRequest.setServerUrl(gateway);
        certRequest.setAppId(cfg.getAppId());
        certRequest.setPrivateKey(cfg.getPrivateKey());
        certRequest.setFormat(FORMAT);
        certRequest.setCharset(CHARSET);
        certRequest.setSignType(signType);
        // 应用公钥证书
        certRequest.setCertContent(appCertContent);
        // 支付宝公钥证书
        certRequest.setAlipayPublicCertContent(alipayPublicCertContent);
        // 支付宝根证书
        certRequest.setRootCertContent(rootCertContent);

        try {
            return new DefaultAlipayClient(certRequest);
        } catch (AlipayApiException e) {
            log.error("创建证书模式客户端失败: appId={}", cfg.getAppId(), e);
            throw new BusinessException("创建证书模式支付宝客户端失败: " + e.getErrMsg());
        }
    }

    // ======================== 证书文件读取 ========================

    /**
     * 读取证书文件内容
     *
     * @param relativePath 证书相对路径（如 certs/2024-08/abc.crt）
     * @return 证书文件全文
     */
    private String readCertContent(String relativePath) {
        if (!StringUtils.hasText(relativePath)) {
            throw new BusinessException("证书路径未配置");
        }
        // 兼容 DB 中带前导 "/" 的路径（如 /certs/xxx.crt），统一按 uploadPath 下的相对路径解析
        String normalized = relativePath.startsWith("/") ? relativePath.substring(1) : relativePath;
        Path certFile = Paths.get(uploadPath, normalized);
        if (!Files.exists(certFile)) {
            log.error("证书文件不存在: {}", certFile);
            throw new BusinessException("证书文件不存在: " + relativePath);
        }
        try {
            String content = Files.readString(certFile, StandardCharsets.UTF_8);
            log.debug("读取证书成功: path={}, size={}", relativePath, content.length());
            return content;
        } catch (IOException e) {
            log.error("读取证书文件失败: {}", certFile, e);
            throw new BusinessException("读取证书文件失败: " + e.getMessage());
        }
    }

    // ======================== 其他私有方法 ========================

    /** 按 id 查询支付宝配置（测试/指定配置下单用），不存在返回 null */
    private AlipayConfig getConfigById(Long id) {
        if (id == null) {
            return null;
        }
        return alipayConfigMapper.selectById(id);
    }

    /**
     * 按权重随机选取当前启用的支付宝配置。
     * 权重越大被选中概率越高；权重 ≤ 0 的配置不会被选中。
     * 示例: A(weight=70) + B(weight=30) → A 有 70% 概率被选, B 有 30%。
     */
    private AlipayConfig getEnabledConfig() {
        return getEnabledConfig(null);
    }

    /** 按支付方式筛选启用配置；tradeType 为空表示不限制（查询/关闭/退款用） */
    private AlipayConfig getEnabledConfig(String tradeType) {
        List<AlipayConfig> configs = alipayConfigMapper.selectList(
                new LambdaQueryWrapper<AlipayConfig>()
                        .eq(AlipayConfig::getStatus, 1));
        // 过滤掉权重为 0 的，并按支付方式筛选
        configs = configs.stream()
                .filter(c -> c.getWeight() != null && c.getWeight() > 0)
                .filter(c -> matchesTradeType(c, tradeType))
                .toList();

        if (configs.isEmpty()) {
            return null;
        }
        if (configs.size() == 1) {
            return configs.get(0);
        }

        // 计算总权重
        int totalWeight = configs.stream().mapToInt(AlipayConfig::getWeight).sum();
        if (totalWeight <= 0) {
            return configs.get(0);
        }

        // 随机选取
        int random = ThreadLocalRandom.current().nextInt(totalWeight);
        int cumulative = 0;
        for (AlipayConfig cfg : configs) {
            cumulative += cfg.getWeight();
            if (random < cumulative) {
                log.info("权重选取配置: configName={}, weight={}/{}, random={}",
                        cfg.getConfigName(), cfg.getWeight(), totalWeight, random);
                return cfg;
            }
        }
        // fallback
        return configs.get(0);
    }

    /** 判断配置的支付方式是否匹配；旧数据无 tradeType 时视为 WAP */
    private boolean matchesTradeType(AlipayConfig c, String tradeType) {
        if (!StringUtils.hasText(tradeType)) {
            return true;
        }
        String t = c.getTradeType();
        if (!StringUtils.hasText(t)) {
            t = AlipayTradeTypeEnum.WAP.getCode();
        }
        return tradeType.equalsIgnoreCase(t);
    }
}
