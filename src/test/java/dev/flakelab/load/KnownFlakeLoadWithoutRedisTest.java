package dev.flakelab.load;

import org.springframework.test.context.TestPropertySource;

@TestPropertySource(
    properties = {"flakelab.lab.enabled=false", "flakelab.known-flakes.cache-enabled=false"})
class KnownFlakeLoadWithoutRedisTest extends KnownFlakeLoadTest {

  @Override
  String name() {
    return "postgres-only";
  }
}
