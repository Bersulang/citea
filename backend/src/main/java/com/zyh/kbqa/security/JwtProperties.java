package com.zyh.kbqa.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("kbqa.jwt")
public record JwtProperties(String secret, Duration ttl) {
}
