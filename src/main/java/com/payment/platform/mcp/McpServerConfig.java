package com.payment.platform.mcp;

import com.payment.platform.common.BusinessException;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * MCP Server 配置 — 唯一 SDK 耦合点
 * <p>
 * 用官方 MCP Java SDK 2.0 注册 5 个工具，以 Streamable HTTP 传输暴露在 /mcp。
 * 工具处理器委托给 {@link McpTools}（SDK 无关），保持与协议层解耦。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "mcp", name = "enabled", havingValue = "true", matchIfMissing = true)
public class McpServerConfig {

    private static final String MCP_ENDPOINT = "/mcp";
    private static final String SERVER_NAME = "payment-platform-mcp";
    private static final String SERVER_VERSION = "1.0.0";

    private final McpTools mcpTools;

    @Bean
    public ServletRegistrationBean<HttpServletStreamableServerTransportProvider> mcpServletRegistration() {
        McpJsonMapper mapper = McpJsonDefaults.getMapper();

        HttpServletStreamableServerTransportProvider transport =
                HttpServletStreamableServerTransportProvider.builder()
                        .mcpEndpoint(MCP_ENDPOINT)
                        .jsonMapper(mapper)
                        .build();

        McpServer.sync(transport)
                .serverInfo(SERVER_NAME, SERVER_VERSION)
                .jsonMapper(mapper)
                .toolCall(tool("createCollectionOrder", createSchema(), "创建智能体收款单，返回二维码或手机网站跳转链接"),
                        (exchange, request) -> call(mapper, () -> mcpTools.createCollectionOrder(request.arguments())))
                .toolCall(tool("queryCollectionOrder", querySchema(), "查询收款单支付状态"),
                        (exchange, request) -> call(mapper, () -> mcpTools.queryCollectionOrder(request.arguments())))
                .toolCall(tool("closeCollectionOrder", closeSchema(), "关闭未支付的收款单"),
                        (exchange, request) -> call(mapper, () -> mcpTools.closeCollectionOrder(request.arguments())))
                .toolCall(tool("refundOrder", refundSchema(), "收款单退款"),
                        (exchange, request) -> call(mapper, () -> mcpTools.refundOrder(request.arguments())))
                .toolCall(tool("generateQrCode", qrSchema(), "生成二维码图片（data URI）"),
                        (exchange, request) -> call(mapper, () -> mcpTools.generateQrCode(request.arguments())))
                .build();

        ServletRegistrationBean<HttpServletStreamableServerTransportProvider> registration =
                new ServletRegistrationBean<>(transport, MCP_ENDPOINT);
        registration.setName("mcpStreamableHttpServlet");
        registration.setAsyncSupported(true);
        registration.setLoadOnStartup(1);
        return registration;
    }

    // ======================== 工具定义（JSON Schema 对齐解决方案 §5.2） ========================

    private static McpSchema.Tool tool(String name, Map<String, Object> inputSchema, String description) {
        return McpSchema.Tool.builder(name, inputSchema).description(description).build();
    }

    private static Map<String, Object> createSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("amount", prop("integer", "收款金额（分），必填"));
        props.put("subject", prop("string", "收款事由/商品标题，必填"));
        props.put("outTradeNo", prop("string", "商户订单号（幂等键），不传则服务端生成"));
        props.put("expireMinutes", prop("integer", "有效期（分钟），默认 15"));
        props.put("scene", enumProp("支付场景：precreate-扫码，wap-手机网站跳转，默认 precreate", "precreate", "wap"));
        props.put("notifyUrl", prop("string", "可选：支付结果异步通知地址"));
        return objectSchema(props, List.of("amount", "subject"));
    }

    private static Map<String, Object> querySchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("outTradeNo", prop("string", "商户订单号（与 orderId 二选一）"));
        props.put("orderId", prop("string", "收款单号（与 outTradeNo 二选一）"));
        return objectSchema(props, null);
    }

    private static Map<String, Object> closeSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("outTradeNo", prop("string", "商户订单号（与 orderId 二选一）"));
        props.put("orderId", prop("string", "收款单号（与 outTradeNo 二选一）"));
        return objectSchema(props, null);
    }

    private static Map<String, Object> refundSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("outTradeNo", prop("string", "商户订单号（与 orderId 二选一）"));
        props.put("orderId", prop("string", "收款单号（与 outTradeNo 二选一）"));
        props.put("refundAmount", prop("integer", "退款金额（分），不传则全额退款"));
        props.put("reason", prop("string", "退款原因，可选"));
        return objectSchema(props, null);
    }

    private static Map<String, Object> qrSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("content", prop("string", "待编码内容，必填"));
        return objectSchema(props, List.of("content"));
    }

    private static Map<String, Object> objectSchema(Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        if (required != null && !required.isEmpty()) {
            schema.put("required", required);
        }
        return schema;
    }

    private static Map<String, Object> prop(String type, String description) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", type);
        p.put("description", description);
        return p;
    }

    private static Map<String, Object> enumProp(String description, String... values) {
        Map<String, Object> p = prop("string", description);
        p.put("enum", List.of(values));
        return p;
    }

    // ======================== 结果包装 ========================

    /** 把工具执行结果包装成 CallToolResult；业务/系统异常转为 isError=true */
    private static McpSchema.CallToolResult call(McpJsonMapper mapper, Supplier<Object> handler) {
        try {
            Object result = handler.get();
            return new McpSchema.CallToolResult(
                    List.of(new McpSchema.TextContent(mapper.writeValueAsString(result))),
                    false, null, null);
        } catch (BusinessException e) {
            log.warn("MCP 工具调用业务异常: code={}, msg={}", e.getCode(), e.getMessage());
            return error(mapper, e.getCode(), e.getMessage());
        } catch (Exception e) {
            log.error("MCP 工具调用异常", e);
            return error(mapper, 500, "系统内部错误");
        }
    }

    private static McpSchema.CallToolResult error(McpJsonMapper mapper, int code, String msg) {
        String text = msg == null ? "" : msg;
        try {
            Map<String, Object> err = new LinkedHashMap<>();
            err.put("code", code);
            err.put("msg", text);
            return new McpSchema.CallToolResult(
                    List.of(new McpSchema.TextContent(mapper.writeValueAsString(err))),
                    true, null, null);
        } catch (Exception ex) {
            String escaped = text.replace("\\", "\\\\").replace("\"", "\\\"");
            return new McpSchema.CallToolResult(
                    List.of(new McpSchema.TextContent("{\"code\":" + code + ",\"msg\":\"" + escaped + "\"}")),
                    true, null, null);
        }
    }
}
