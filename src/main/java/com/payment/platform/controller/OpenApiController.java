package com.payment.platform.controller;

import com.payment.platform.common.BusinessException;
import com.payment.platform.common.Result;
import com.payment.platform.dto.req.OpenOrderCreateReq;
import com.payment.platform.dto.req.OpenOrderQueryReq;
import com.payment.platform.service.OpenApiService;
import com.payment.platform.service.QrCodeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Map;

/**
 * 开放API — 供外部商户系统调用（订单创建/查询）
 * <p>
 * 下单/查询需在请求体携带 appId/timestamp/nonce/sign，由 ApiSignFilter 统一验签；
 * 支付链接 /pay/{orderNo} 与跳转链接 /redirect/{orderNo} 由浏览器直接打开，无需验签。
 */
@Slf4j
@Tag(name = "开放API", description = "外部商户调用接口")
@RestController
@RequestMapping("/api/open")
@RequiredArgsConstructor
public class OpenApiController {

    private final OpenApiService openApiService;
    private final QrCodeService qrCodeService;

    @Value("${app.open-api-base-url}")
    private String openApiBaseUrl;

    /** 微信内置浏览器打开支付链接时的引导页（提示用户去浏览器打开完成支付） */
    private static final String WX_GUIDE_HTML = """
            <!DOCTYPE html>
            <html lang="zh">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
            <title>请使用浏览器打开</title>
            <style>
            .wx-guide-mask {
                position: fixed; top: 0; left: 0; right: 0; bottom: 0;
                width: 100%; height: 100%;
                background-color: #ffffff;
                z-index: 9999;
                overflow-y: auto;
                -webkit-overflow-scrolling: touch;
                display: flex; flex-direction: column; align-items: stretch;
            }
            .wx-guide-hand {
                position: absolute; top: 6px; right: 12px; z-index: 10;
                display: flex; flex-direction: column; align-items: center;
                animation: wx-hand-bounce 1.2s ease-in-out infinite;
            }
            .wx-guide-hand .finger { font-size: 52px; line-height: 1; transform: rotate(45deg); display: inline-block; }
            .wx-guide-hand .label { font-size: 15px; font-weight: bold; color: #e64340; margin-top: 4px; white-space: nowrap; }
            .wx-guide-body {
                align-self: center; width: 100%; max-width: 400px; box-sizing: border-box;
                padding: 60px 24px 56px; display: flex; flex-direction: column; align-items: center; text-align: center;
            }
            .wx-guide-step { font-size: 17px; color: #e64340; line-height: 1.9; }
            .wx-guide-hl { font-weight: bold; }
            .wx-guide-browsers { display: flex; align-items: flex-start; justify-content: center; margin: 28px 0 0 0; }
            .wx-browser { display: flex; flex-direction: column; align-items: center; margin: 0 16px; }
            .wx-browser img { display: block; }
            .wx-b-name { font-size: 11px; color: #666; margin-top: 6px; }
            .wx-guide-copy { width: 100%; margin-top: 32px; padding-top: 20px; border-top: 1px solid #eee; }
            .wx-guide-copy-tip { font-size: 13px; color: #999; margin-bottom: 12px; }
            .wx-guide-url { font-size: 12px; color: #999; word-break: break-all; background-color: #f5f5f5; border-radius: 4px; padding: 10px; margin-bottom: 12px; text-align: left; }
            .wx-guide-btn { display: block; width: 100%; box-sizing: border-box; background-color: #5cb85c; color: #fff; border-radius: 4px; padding: 12px 0; font-size: 16px; text-decoration: none; cursor: pointer; text-align: center; }
            @keyframes wx-hand-bounce {
                0%, 100% { transform: translateY(0); }
                50% { transform: translateY(-10px); }
            }
            </style>
            </head>
            <body>
            <div class="wx-guide-mask">
                <div class="wx-guide-hand">
                    <span class="finger">👆</span>
                    <span class="label">点击右上角</span>
                </div>
                <div class="wx-guide-body">
                    <div class="wx-guide-step">在弹出的菜单中点击</div>
                    <div class="wx-guide-step"><span class="wx-guide-hl">在默认浏览器中打开</span>并完成支付</div>
                    <div class="wx-guide-browsers">
                        <div class="wx-browser"><img src="/img/browser-chrome.svg" width="40" height="40" alt="Chrome"/><span class="wx-b-name">Chrome</span></div>
                        <div class="wx-browser"><img src="/img/huawei_browser-512px.png" height="40" alt="默认浏览器"/><span class="wx-b-name">默认浏览器</span></div>
                        <div class="wx-browser"><img src="/img/browser-360.png" width="40" height="40" alt="360浏览器"/><span class="wx-b-name">360浏览器</span></div>
                    </div>
                    <div class="wx-guide-copy">
                        <div class="wx-guide-copy-tip">或复制链接到浏览器中打开</div>
                        <div class="wx-guide-url" id="wxGuideUrl"></div>
                        <a class="wx-guide-btn" onclick="copyUrl()">复制链接</a>
                    </div>
                </div>
            </div>
            <script>
            document.getElementById('wxGuideUrl').innerText = window.location.href;
            function copyUrl() {
                var url = window.location.href;
                if (navigator.clipboard && navigator.clipboard.writeText) {
                    navigator.clipboard.writeText(url).then(function () {
                        alert('链接已复制，请在浏览器中粘贴打开');
                    }, function () {
                        fallbackCopy(url);
                    });
                } else {
                    fallbackCopy(url);
                }
            }
            function fallbackCopy(text) {
                var ta = document.createElement('textarea');
                ta.value = text;
                ta.style.position = 'fixed';
                ta.style.opacity = '0';
                document.body.appendChild(ta);
                ta.select();
                try {
                    document.execCommand('copy');
                    alert('链接已复制，请在浏览器中粘贴打开');
                } catch (e) {
                    alert('复制失败，请长按上方链接手动复制');
                }
                document.body.removeChild(ta);
            }
            </script>
            </body>
            </html>
            """;

    /** 支付宝二维码收银台（普通浏览器/电脑打开支付链接时展示） */
    private static final String ALIPAY_CASHIER_HTML = """
            <!DOCTYPE html>
            <html lang="zh">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
            <title>收银台</title>
            <style>
            * { margin: 0; padding: 0; box-sizing: border-box; }
            body { background: #f5f6fa; font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", sans-serif; }
            .cashier { max-width: 420px; margin: 0 auto; padding: 24px 16px 40px; }
            .card { background: #fff; border-radius: 16px; padding: 28px 20px; box-shadow: 0 2px 12px rgba(0,0,0,0.06); }
            .amount-label { font-size: 14px; color: #999; text-align: center; }
            .amount { font-size: 40px; font-weight: 700; color: #1a1a1a; text-align: center; margin-top: 8px; }
            .order-no { font-size: 12px; color: #999; text-align: center; margin-top: 8px; word-break: break-all; }
            .qr-box { margin: 24px auto 0; width: 220px; height: 220px; padding: 10px; background: #fff; border: 1px solid #eee; border-radius: 12px; }
            .qr-box img { width: 100%; height: 100%; display: block; }
            .hint { font-size: 15px; color: #00B464; text-align: center; margin-top: 16px; font-weight: 500; }
            .pay-btn { display: block; width: 100%; margin-top: 24px; padding: 14px; font-size: 17px; font-weight: 600; color: #fff; background: #00B464; border: none; border-radius: 12px; cursor: pointer; letter-spacing: 1px; }
            .pay-btn:active { background: #009A52; }
            </style>
            </head>
            <body>
            <div class="cashier">
                <div class="card">
                    <div class="amount-label">订单金额</div>
                    <div class="amount">¥{{amount}}</div>
                    <div class="order-no">订单号：{{orderNo}}</div>
                    <div class="qr-box"><img src="{{qrImage}}" alt="支付二维码" /></div>
                    <div class="hint">支付宝扫一扫，快捷支付</div>
                    <button class="pay-btn" data-href="{{buttonUrl}}" onclick="window.location.href=this.getAttribute('data-href')">立即支付</button>
                </div>
            </div>
            </body>
            </html>
            """;

    /** 支付宝当面付二维码页（打开 F2F 支付链接时展示，顾客用支付宝 App 扫码付款） */
    private static final String F2F_QR_HTML = """
            <!DOCTYPE html>
            <html lang="zh">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
            <title>当面付</title>
            <style>
            * { margin: 0; padding: 0; box-sizing: border-box; }
            body { background: #f5f6fa; font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", sans-serif; }
            .cashier { max-width: 420px; margin: 0 auto; padding: 24px 16px 40px; }
            .card { background: #fff; border-radius: 16px; padding: 28px 20px; box-shadow: 0 2px 12px rgba(0,0,0,0.06); }
            .amount-label { font-size: 14px; color: #999; text-align: center; }
            .amount { font-size: 40px; font-weight: 700; color: #1a1a1a; text-align: center; margin-top: 8px; }
            .order-no { font-size: 12px; color: #999; text-align: center; margin-top: 8px; word-break: break-all; }
            .qr-box { margin: 24px auto 0; width: 220px; height: 220px; padding: 10px; background: #fff; border: 1px solid #eee; border-radius: 12px; }
            .qr-box img { width: 100%; height: 100%; display: block; }
            .hint { font-size: 15px; color: #00B464; text-align: center; margin-top: 16px; font-weight: 500; }
            </style>
            </head>
            <body>
            <div class="cashier">
                <div class="card">
                    <div class="amount-label">订单金额</div>
                    <div class="amount">¥{{amount}}</div>
                    <div class="order-no">订单号：{{orderNo}}</div>
                    <div class="qr-box"><img src="{{qrImage}}" alt="当面付二维码" /></div>
                    <div class="hint">支付宝扫一扫，当面付款</div>
                </div>
            </div>
            </body>
            </html>
            """;

    @Operation(summary = "创建订单（返回支付链接）")
    @PostMapping("/order/create")
    public Result<Map<String, Object>> createOrder(@RequestBody OpenOrderCreateReq req) {
        log.info("[开放API] 创建订单入参: {}", req);
        Map<String, Object> data = openApiService.createOrder(req);
        log.info("[开放API] 创建订单出参: {}", data);
        return Result.ok(data);
    }

    @Operation(summary = "查询订单")
    @PostMapping("/order/query")
    public Result<Map<String, Object>> queryOrder(@RequestBody OpenOrderQueryReq req) {
        log.info("[开放API] 查询订单入参: {}", req);
        Map<String, Object> data = openApiService.queryOrder(req);
        log.info("[开放API] 查询订单出参: {}", data);
        return Result.ok(data);
    }

    @Operation(summary = "支付链接（浏览器直接打开）")
    @GetMapping("/pay/{orderNo}")
    public void pay(@PathVariable String orderNo,
                    HttpServletRequest request,
                    HttpServletResponse response) throws IOException {
        // 微信内置浏览器打开：支付宝/微信H5支付均会被微信拦截，跳转到「去浏览器打开」引导页
        if (isWechat(request)) {
            writeWxGuideHtml(response);
            return;
        }
        try {
            Map<String, String> params = openApiService.pay(orderNo, resolveClientIp(request));
            String payChannel = params.getOrDefault("payChannel", "");
            boolean forceWap = "1".equals(request.getParameter("wap"));
            log.info("[开放API] forceWap："+request.getParameter("wap"));
            // 支付宝当面付：渲染预下单二维码，顾客用支付宝 App 扫码即可付款
            if (StringUtils.hasText(params.get("qrCode"))) {
                writeF2fQrHtml(response, params);
                return;
            }
            // 电脑端 + 普通浏览器（未强制跳转）：渲染「扫码跳转支付」二维码收银台
            if (!forceWap && isNormalBrowser(request) && isDesktop(request)) {
                log.info("[开放API] 电脑端");
                writeAlipayCashierHtml(response, params);
                return;
            }
            // 手机普通浏览器 / 强制跳转：直接进入支付
            if ("WECHAT".equalsIgnoreCase(payChannel)) {
                log.info("[开放API] 手机普通浏览器 / 强制跳转：直接进入支付");
                if (StringUtils.hasText(params.get("mwebUrl"))) {
                    response.sendRedirect(params.get("mwebUrl"));
                } else {
                    writeErrorHtml(response, "微信支付链接生成失败");
                }
                return;
            }
            if (StringUtils.hasText(params.get("alipayForm"))) {
                response.setContentType("text/html;charset=UTF-8");
                response.getWriter().write(params.get("alipayForm"));
                return;
            }
            writeErrorHtml(response, "支付参数缺失");
        } catch (BusinessException e) {
            writeErrorHtml(response, e.getMessage());
        }
    }

    @Operation(summary = "支付完成跳转（浏览器回调）")
    @GetMapping("/redirect/{orderNo}")
    public void redirect(@PathVariable String orderNo, HttpServletResponse response) throws IOException {
        response.sendRedirect(openApiService.getReturnUrl(orderNo));
    }

    private boolean isWechat(HttpServletRequest request) {
        String ua = request.getHeader("User-Agent");
        return StringUtils.hasText(ua) && ua.toLowerCase().contains("micromessenger");
    }

    /** 判断是否为手机/平板浏览器（用于区分电脑端，扫码后由手机落地直接进入支付） */
    private boolean isMobile(HttpServletRequest request) {
        String ua = request.getHeader("User-Agent");
        if (!StringUtils.hasText(ua)) {
            return false;
        }
        ua = ua.toLowerCase();
        return ua.contains("android") || ua.contains("iphone") || ua.contains("ipad")
                || ua.contains("ipod") || ua.contains("windows phone")
                || ua.contains("mobile") || ua.contains("blackberry");
    }

    /** 判断是否为支付宝 App 内置浏览器 */
    private boolean isAlipay(HttpServletRequest request) {
        String ua = request.getHeader("User-Agent");
        return StringUtils.hasText(ua)
                && (ua.toLowerCase().contains("alipayclient") || ua.toLowerCase().contains("alipaydefined"));
    }

    /** 判断是否为普通浏览器（非微信、非支付宝内置浏览器） */
    private boolean isNormalBrowser(HttpServletRequest request) {
        return !isWechat(request) && !isAlipay(request);
    }

    /** 判断是否为电脑端浏览器（非手机/平板） */
    private boolean isDesktop(HttpServletRequest request) {
        return !isMobile(request);
    }

    private void writeWxGuideHtml(HttpServletResponse response) throws IOException {
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write(WX_GUIDE_HTML);
    }

    /** 渲染当面付二维码页：金额 + 订单号 + 支付宝预下单二维码（内容=qr.alipay.com） */
    private void writeF2fQrHtml(HttpServletResponse response, Map<String, String> params) throws IOException {
        String orderNo = params.getOrDefault("orderNo", "");
        String qrImage = qrCodeService.encodeToDataUri(params.getOrDefault("qrCode", ""));
        String html = F2F_QR_HTML
                .replace("{{amount}}", htmlEscape(params.getOrDefault("amount", "")))
                .replace("{{orderNo}}", htmlEscape(orderNo))
                .replace("{{qrImage}}", qrImage);
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write(html);
    }

    /** 渲染二维码收银台：金额 + 订单号 + 二维码（内容=支付链接，扫码跳转支付）+ 立即支付 */
    private void writeAlipayCashierHtml(HttpServletResponse response, Map<String, String> params) throws IOException {
        String orderNo = params.getOrDefault("orderNo", "");
        String payUrl = openApiBaseUrl + "/api/open/pay/" + orderNo;
        String qrImage = qrCodeService.encodeToDataUri(payUrl);
        String html = ALIPAY_CASHIER_HTML
                .replace("{{amount}}", htmlEscape(params.getOrDefault("amount", "")))
                .replace("{{orderNo}}", htmlEscape(orderNo))
                .replace("{{qrImage}}", qrImage)
                .replace("{{buttonUrl}}", htmlEscape(payUrl + "?wap=1"));
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write(html);
    }

    private String htmlEscape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private void writeErrorHtml(HttpServletResponse response, String msg) throws IOException {
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write(
                "<html><body style='font-family:sans-serif;padding:40px;text-align:center'>"
                        + "<h2>" + msg + "</h2></body></html>");
    }

    private String resolveClientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(xff)) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
