package com.example.devforge.ratelimit;

import java.time.Duration;

public interface RateLimiter {

  Decision acquire(String key, int limit, Duration window);

  record Decision(boolean allowed, int remaining, long retryAfterSeconds) {}
}
