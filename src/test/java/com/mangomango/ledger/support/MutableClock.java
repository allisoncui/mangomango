// Generated using Claude Code.

package com.mangomango.ledger.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A UTC clock that tests can set and move forward, so time-dependent behavior (budget periods,
 * future catalog prices, recommendation look-back) can be tested deterministically.
 */
public final class MutableClock extends Clock {

  private final AtomicReference<Instant> now;

  /** Creates a clock that reads {@code start} until it is changed. */
  public MutableClock(Instant start) {
    this.now = new AtomicReference<>(start);
  }

  /** Sets the current time. */
  public void set(Instant instant) {
    now.set(instant);
  }

  /** Moves the current time forward by {@code amount}. */
  public void advance(Duration amount) {
    now.updateAndGet(t -> t.plus(amount));
  }

  @Override
  public ZoneId getZone() {
    return ZoneOffset.UTC;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    return this;
  }

  @Override
  public Instant instant() {
    return now.get();
  }
}
