package com.payment.platform.security;

import com.payment.platform.mcp.McpProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * MCP 接口 API Key 鉴权过滤器
 * <p>
 * 对 /mcp 校验 Authorization: Bearer &lt;api-key&gt;（与 mcp.api-key 匹配）。
 * api-key 为空时视为关闭鉴权（仅限本地调试），直接放行。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class McpApiKeyAuthFilter extends OncePerRequestFilter {

    private static final String MCP_PREFIX = "/mcp";

    private final McpProperties mcpProperties;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!mcpProperties.isEnabled()) {
            return true;
        }
        String path = request.getServletPath();
        return !(path.equals(MCP_PREFIX) || path.startsWith(MCP_PREFIX + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String apiKey = mcpProperties.getApiKey();
        if (!StringUtils.hasText(apiKey)) {
            filterChain.doFilter(request, response);
            return;
        }
        String auth = request.getHeader("Authorization");
        String token = (auth != null && auth.startsWith("Bearer ")) ? auth.substring(7) : null;
        if (apiKey.equals(token)) {
            filterChain.doFilter(request, response);
            return;
        }
        log.warn("MCP 鉴权失败: path={}, ip={}", request.getServletPath(), request.getRemoteAddr());
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":401,\"msg\":\"Unauthorized\"}");
    }
}
