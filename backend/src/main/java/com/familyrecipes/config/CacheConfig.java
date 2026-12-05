package com.familyrecipes.config;

import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 单机缓存：当前部署是单实例、低流量，用进程内缓存即可，不引入 Redis。
 * 多实例部署前需要替换为集中式缓存。
 */
@Configuration
public class CacheConfig {

    @Bean
    public CacheManager cacheManager() {
        return new ConcurrentMapCacheManager("config", "ingredientCatalog");
    }
}
