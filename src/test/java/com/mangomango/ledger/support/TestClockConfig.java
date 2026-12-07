// Generated using Claude Code.

package com.mangomango.ledger.support;

import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Replaces the application's system clock with a {@link MutableClock} in Spring integration
 * tests. Marked {@code @Primary}, so every service that injects {@code Clock} receives it.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestClockConfig {

  /** Time the clock is reset to before each test: mid-month, so periods are unambiguous. */
  public static final Instant START = Instant.parse("2026-10-15T12:00:00Z");

  /** The shared test clock. */
  @Bean
  @Primary
  public MutableClock testClock() {
    return new MutableClock(START);
  }
}
