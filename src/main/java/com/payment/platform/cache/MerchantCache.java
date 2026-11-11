package com.payment.platform.cache;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.payment.platform.entity.Merchant;
import com.payment.platform.mapper.MerchantMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 商户本地缓存：缓存 openapi 下单路径高频读取的商户信息（按 merchantNo）。
 * <p>
 * - 读：命中直接返回，未命中回源 DB 并缓存（TTL 仅作兜底）；
 * - 写：商户信息/状态/密钥变更时由 {@code MerchantServiceImpl} 主动 {@link #evict(String)}，
 *   保证停用/改密/改白名单等即时生效。
 * <p>
 * 缓存对象被读取方视作只读（ApiSignFilter / OpenApiServiceImpl 仅读取字段，不修改）。
 */
@Component
@RequiredArgsConstructor
public class MerchantCache {

    /** 兜底 TTL：正常靠主动失效，此处仅防 DB 被外部直接修改后长时间不生效 */
    private static final long TTL_MS = 60_000L;
    private static final int MAX_SIZE = 10_000;

    private final MerchantMapper merchantMapper;

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    public Merchant getByNo(String merchantNo) {
        Entry entry = cache.get(merchantNo);
        long now = System.currentTimeMillis();
        if (entry != null && entry.expireAt > now) {
            return entry.merchant;
        }
        Merchant merchant = merchantMapper.selectOne(
                new LambdaQueryWrapper<Merchant>()
                        .eq(Merchant::getMerchantNo, merchantNo)
                        .last("LIMIT 1"));
        if (merchant == null) {
            cache.remove(merchantNo);
            return null;
        }
        put(merchantNo, merchant);
        return merchant;
    }

    /** 商户信息变更后主动失效对应缓存 */
    public void evict(String merchantNo) {
        if (merchantNo != null) {
            cache.remove(merchantNo);
        }
    }

    private void put(String merchantNo, Merchant merchant) {
        if (cache.size() >= MAX_SIZE) {
            long now = System.currentTimeMillis();
            cache.entrySet().removeIf(e -> e.getValue().expireAt <= now);
        }
        cache.put(merchantNo, new Entry(merchant, System.currentTimeMillis() + TTL_MS));
    }

    private static final class Entry {
        final Merchant merchant;
        final long expireAt;

        Entry(Merchant merchant, long expireAt) {
            this.merchant = merchant;
            this.expireAt = expireAt;
        }
    }
}
