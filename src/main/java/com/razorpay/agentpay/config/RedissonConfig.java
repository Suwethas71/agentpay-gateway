package com.razorpay.agentpay.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RedissonConfig {

    private static final Logger log = LoggerFactory.getLogger(RedissonConfig.class);

    @Value("${redisson.single-server-config.address}")
    private String redisAddress;

    @Value("${redisson.single-server-config.connection-minimum-idle-size:2}")
    private int minIdleSize;

    @Value("${redisson.single-server-config.connection-pool-size:10}")
    private int poolSize;

    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient() {
        log.info("Initializing Redisson distributed lock client -> {}", redisAddress);
        Config config = new Config();
        config.useSingleServer()
                .setAddress(redisAddress)
                .setConnectionMinimumIdleSize(minIdleSize)
                .setConnectionPoolSize(poolSize)
                .setRetryAttempts(3)
                .setRetryInterval(1500)
                .setTimeout(3000);
        return Redisson.create(config);
    }
}
