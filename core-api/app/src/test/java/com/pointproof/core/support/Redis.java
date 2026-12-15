package com.pointproof.core.support;

import org.springframework.data.redis.core.StringRedisTemplate;

public final class Redis {

    private Redis() {
    }

    public static void flush(StringRedisTemplate redis) {
        redis.execute((org.springframework.data.redis.core.RedisCallback<Object>) c -> {
            c.serverCommands().flushAll();
            return null;
        });
    }
}
