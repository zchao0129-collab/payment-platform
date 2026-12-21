package com.payment.platform.common.utils;

/**
 * 敏感信息脱敏工具：保留前后各 10 位，中间用 * 号代替。
 */
public final class SecretMaskUtil {

    private static final int KEEP = 10;
    private static final String MASK = "******";

    private SecretMaskUtil() {
    }

    /**
     * 脱敏：保留前后各 {@value KEEP} 位，中间用 * 号代替。
     * 长度不足 2*KEEP 的短串改为保留前后各 4 位；更短则整体掩码，避免泄露。
     */
    public static String mask(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        if (value.length() <= 2 * KEEP) {
            if (value.length() <= 8) {
                return MASK;
            }
            return value.substring(0, 4) + MASK + value.substring(value.length() - 4);
        }
        return value.substring(0, KEEP) + MASK + value.substring(value.length() - KEEP);
    }

    /**
     * 是否已被脱敏。真实密钥/证书内容（base64/PEM）不会包含 '*'，可据此识别前端回传的掩码值。
     */
    public static boolean isMasked(String value) {
        return value != null && value.contains("*");
    }
}
