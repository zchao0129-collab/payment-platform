package com.payment.platform.dto.collection;

/**
 * 生成二维码出参
 *
 * @param imageDataUri data:image/png;base64,... 图片
 */
public record GenerateQrCodeResponse(
        String imageDataUri
) {
}
