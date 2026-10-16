package com.payment.platform.mcp;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * MCP Server 配置
 */
@Data
@Component
@ConfigurationProperties(prefix = "mcp")
public class McpProperties {

    /** 是否启用 MCP Server */
    private boolean enabled = true;

    /** 接入鉴权 API Key（为空则关闭鉴权，仅限本地调试） */
    private String apiKey = "";

    /** 单笔金额上限（分），0=不限 */
    private long maxAmountInCents = 0;

    /** 对外基地址（用于拼接 WAP 跳转链接） */
    private String baseUrl = "http://localhost:8080";

    /** 传输方式: streamable-http / stdio */
    private String transport = "streamable-http";
}
