package com.example.cacher.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(CacheCleanupProperties.class)
public class SchedulingConfig {}
