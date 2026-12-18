package com.finflow.config;

import io.lettuce.core.ClientOptions;
import org.springframework.boot.autoconfigure.data.redis.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redis client settings. Redis only speeds up idempotency and rate limiting, so a failed command
 * must cost little (see {@code docs/decisions/0002-redis-outage-behaviour.md}).
 */
@Configuration
public class RedisConfig {

  /**
   * While disconnected, fail Redis commands at once instead of queueing each one until the command
   * timeout. Callers treat the failure as "Redis unavailable" and carry on.
   */
  @Bean
  public LettuceClientOptionsBuilderCustomizer rejectCommandsWhileDisconnected() {
    return options ->
        options.disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
  }
}
