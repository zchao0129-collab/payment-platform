package com.payment.platform.service;

import com.payment.platform.entity.AlipayConfig;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

public interface AlipayConfigService {

    /** 查询所有配置 */
    List<AlipayConfig> listAll();

    /** 保存配置 */
    void save(AlipayConfig config);

    /** 删除配置 */
    void delete(Long id);

    /** 启用配置（不影响其他配置，允许同时启用多个） */
    void enable(Long id);

    /** 更新配置状态 */
    void updateStatus(Long id, Integer status);

    /** 测试：用该配置创建测试订单，返回 { orderNo, tradeType, payUrl } 供前端弹窗复制 */
    Map<String, Object> createTestOrder(Long id);

    /** 上传证书文件，返回存储路径 */
    String uploadCertFile(MultipartFile file);
}
