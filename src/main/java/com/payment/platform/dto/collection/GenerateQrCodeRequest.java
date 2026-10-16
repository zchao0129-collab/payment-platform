package com.payment.platform.dto.collection;

/**
 * 生成二维码入参
 *
 * @param content 待编码内容（如当面付 qr_code 串）
 */
public record GenerateQrCodeRequest(
        String content
) {
}
