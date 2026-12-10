package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录失败限速：避免在线暴力破解。单实例内存计数，重启后清零。
 * 账号维度 8 次/15 分钟，来源 IP 维度 30 次/15 分钟，任一触发即 429。
 * 本机只跑一个后端进程，多实例部署时应换成 Redis 计数。
 */
@Component
public class LoginThrottle {
    private static final long WINDOW_MS = 15 * 60 * 1000L;
    private static final int ACCOUNT_LIMIT = 8;
    private static final int ADDRESS_LIMIT = 30;

    private final Map<String, Counter> counters = new ConcurrentHashMap<>();

    private static final class Counter {
        long windowStart;
        int count;
    }

    /** 登录前调用，超限直接拒绝。 */
    public void check(String account, String address) {
        if (exceeded(accountKey(account), ACCOUNT_LIMIT) || exceeded(addressKey(address), ADDRESS_LIMIT)) {
            throw new ApiException(429, "尝试次数过多，请 15 分钟后再试");
        }
    }

    public void failed(String account, String address) {
        bump(accountKey(account));
        bump(addressKey(address));
        purgeIfNeeded();
    }

    public void succeeded(String account, String address) {
        counters.remove(accountKey(account));
        counters.remove(addressKey(address));
    }

    private static String accountKey(String account) {
        return "a:" + (account == null ? "" : account.trim().toLowerCase(java.util.Locale.ROOT));
    }

    private static String addressKey(String address) {
        return "i:" + (address == null ? "unknown" : address);
    }

    private boolean exceeded(String key, int limit) {
        Counter counter = counters.get(key);
        if (counter == null) return false;
        synchronized (counter) {
            if (System.currentTimeMillis() - counter.windowStart > WINDOW_MS) {
                counter.count = 0;
                counter.windowStart = System.currentTimeMillis();
                return false;
            }
            return counter.count >= limit;
        }
    }

    private void bump(String key) {
        Counter counter = counters.computeIfAbsent(key, k -> {
            Counter c = new Counter();
            c.windowStart = System.currentTimeMillis();
            return c;
        });
        synchronized (counter) {
            long now = System.currentTimeMillis();
            if (now - counter.windowStart > WINDOW_MS) {
                counter.windowStart = now;
                counter.count = 0;
            }
            counter.count++;
        }
    }

    private void purgeIfNeeded() {
        if (counters.size() < 2000) return;
        long now = System.currentTimeMillis();
        counters.entrySet().removeIf(e -> now - e.getValue().windowStart > WINDOW_MS);
    }

    /** 测试与运维用：清空计数。 */
    public void clear() {
        counters.clear();
    }
}
