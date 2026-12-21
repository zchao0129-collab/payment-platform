package com.payment.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.payment.platform.common.BusinessException;
import com.payment.platform.common.utils.SecretMaskUtil;
import com.payment.platform.enums.AlipayTradeTypeEnum;
import com.payment.platform.entity.AlipayConfig;
import com.payment.platform.entity.Merchant;
import com.payment.platform.entity.Order;
import com.payment.platform.mapper.AlipayConfigMapper;
import com.payment.platform.mapper.MerchantMapper;
import com.payment.platform.mapper.OrderMapper;
import com.payment.platform.service.AlipayConfigService;
import com.payment.platform.service.AlipayPaymentService;
import com.payment.platform.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AlipayConfigServiceImpl implements AlipayConfigService {

    private final AlipayConfigMapper alipayConfigMapper;
    private final OrderService orderService;
    private final MerchantMapper merchantMapper;
    private final OrderMapper orderMapper;
    private final AlipayPaymentService alipayPaymentService;

    /** 证书文件允许的扩展名 */
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            ".crt", ".cer", ".pem", ".p12", ".pfx", ".key"
    );

    /** 证书存储子目录 */
    private static final String CERT_SUB_DIR = "certs";

    @Value("${file.upload-path}")
    private String uploadPath;

    @Value("${app.cashier-base-url}")
    private String cashierBaseUrl;

    @Override
    public List<AlipayConfig> listAll() {
        List<AlipayConfig> list = alipayConfigMapper.selectList(
                new LambdaQueryWrapper<AlipayConfig>()
                        .orderByDesc(AlipayConfig::getCreatedAt));
        // 敏感字段脱敏：私钥/公钥仅保留前后各 10 位，中间用 * 号代替
        for (AlipayConfig config : list) {
            config.setPrivateKey(SecretMaskUtil.mask(config.getPrivateKey()));
            config.setAlipayPublicKey(SecretMaskUtil.mask(config.getAlipayPublicKey()));
            config.setAppPublicKey(SecretMaskUtil.mask(config.getAppPublicKey()));
        }
        return list;
    }

    @Override
    public void save(AlipayConfig config) {
        if (config.getId() != null) {
            // 编辑场景：前端回传的是脱敏值（含 *）时，保留库中原值，避免覆盖真实密钥
            AlipayConfig existing = alipayConfigMapper.selectById(config.getId());
            if (existing != null) {
                if (SecretMaskUtil.isMasked(config.getPrivateKey())) {
                    config.setPrivateKey(existing.getPrivateKey());
                }
                if (SecretMaskUtil.isMasked(config.getAlipayPublicKey())) {
                    config.setAlipayPublicKey(existing.getAlipayPublicKey());
                }
                if (SecretMaskUtil.isMasked(config.getAppPublicKey())) {
                    config.setAppPublicKey(existing.getAppPublicKey());
                }
            }
            alipayConfigMapper.updateById(config);
            log.info("支付宝配置更新: id={}", config.getId());
        } else {
            // 新增配置默认停用，需手动启用
            if (config.getStatus() == null) {
                config.setStatus(2);
            }
            if (config.getWeight() == null) {
                config.setWeight(100);
            }
            if (config.getTradeType() == null) {
                config.setTradeType(AlipayTradeTypeEnum.WAP.getCode());
            }
            alipayConfigMapper.insert(config);
            log.info("支付宝配置新增: id={}, status={}, weight={}", config.getId(), config.getStatus(), config.getWeight());
        }
    }

    @Override
    public void delete(Long id) {
        AlipayConfig config = alipayConfigMapper.selectById(id);
        if (config == null) {
            throw new BusinessException("配置不存在");
        }
        alipayConfigMapper.deleteById(id);
        log.info("支付宝配置删除: id={}", id);
    }

    @Override
    @Transactional
    public void enable(Long id) {
        AlipayConfig config = alipayConfigMapper.selectById(id);
        if (config == null) {
            throw new BusinessException("配置不存在");
        }
        // 允许同时启用多个配置，仅启用当前配置
        config.setStatus(1);
        alipayConfigMapper.updateById(config);
        log.info("支付宝配置启用: id={}", id);
    }

    @Override
    public void updateStatus(Long id, Integer status) {
        AlipayConfig config = alipayConfigMapper.selectById(id);
        if (config == null) {
            throw new BusinessException("配置不存在");
        }
        // 允许同时启用多个配置，仅切换当前配置状态
        config.setStatus(status != null && status == 1 ? 1 : 2);
        alipayConfigMapper.updateById(config);
        log.info("支付宝配置状态更新: id={}, status={}", id, status);
    }

    @Override
    public Map<String, Object> createTestOrder(Long id) {
        AlipayConfig config = alipayConfigMapper.selectById(id);
        if (config == null) {
            throw new BusinessException("配置不存在");
        }

        // 找一个可用商户用于创建测试订单
        Merchant merchant = merchantMapper.selectOne(
                new LambdaQueryWrapper<Merchant>()
                        .eq(Merchant::getStatus, 1)
                        .last("LIMIT 1"));
        if (merchant == null) {
            throw new BusinessException("暂无可用商户，无法创建测试订单");
        }

        String tradeType = StringUtils.hasText(config.getTradeType())
                ? config.getTradeType() : AlipayTradeTypeEnum.WAP.getCode();
        BigDecimal amount = new BigDecimal("0.01");

        // 创建测试订单（使用该配置对应的支付方式）
        Order order = orderService.createOrder(merchant.getId(), "支付宝配置测试",
                amount, null, "配置[" + config.getConfigName() + "]测试订单");
        order.setPayChannel("ALIPAY");
        order.setTradeType(tradeType);
        orderMapper.updateById(order);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderNo", order.getOrderNo());
        result.put("tradeType", tradeType);
        if (AlipayTradeTypeEnum.isF2F(tradeType)) {
            // 当面付：返回二维码内容作为支付链接，可直接复制
            Map<String, String> f2f = alipayPaymentService.buildF2FPay(order.getOrderNo(), amount, order.getProductName(), id);
            result.put("payUrl", f2f.getOrDefault("qrCode", ""));
        } else {
            // 手机网站支付：返回收银台支付页链接，打开后跳转支付宝收银台
            result.put("payUrl", cashierBaseUrl + "/api/open/pay/" + order.getOrderNo());
        }
        log.info("支付宝配置测试订单创建: configId={}, tradeType={}, orderNo={}",
                id, tradeType, order.getOrderNo());
        return result;
    }

    @Override
    public String uploadCertFile(MultipartFile file) {
        // 1. 非空校验
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要上传的证书文件");
        }

        // 2. 扩展名校验
        String originalName = file.getOriginalFilename();
        if (originalName == null || originalName.isBlank()) {
            throw new BusinessException("文件名不能为空");
        }
        String ext = "";
        int dot = originalName.lastIndexOf('.');
        if (dot >= 0) {
            ext = originalName.substring(dot).toLowerCase();
        }
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new BusinessException("不支持的文件格式: " + ext + "，允许: " + String.join(", ", ALLOWED_EXTENSIONS));
        }

        // 3. 大小限制 (最大 2 MB)
        if (file.getSize() > 2 * 1024 * 1024) {
            throw new BusinessException("证书文件不能超过 2 MB");
        }

        // 4. 构建目标路径: {uploadPath}/certs/{yyyy-MM}/{uuid}{ext}
        String dateDir = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        String savedName = UUID.randomUUID().toString().replace("-", "") + ext;
        Path targetDir = Paths.get(uploadPath, CERT_SUB_DIR, dateDir);
        Path targetFile = targetDir.resolve(savedName);

        try {
            Files.createDirectories(targetDir);
            Files.copy(file.getInputStream(), targetFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("证书文件写入失败: {}", targetFile, e);
            throw new BusinessException("文件保存失败，请稍后重试");
        }

        // 5. 返回相对路径（相对于 uploadPath）
        String relativePath = CERT_SUB_DIR + "/" + dateDir + "/" + savedName;
        log.info("证书上传成功: original={}, saved={}, size={}B", originalName, relativePath, file.getSize());
        return relativePath;
    }
}
