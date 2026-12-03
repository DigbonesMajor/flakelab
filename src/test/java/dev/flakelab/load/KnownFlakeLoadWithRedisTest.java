package dev.flakelab.load;

import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "flakelab.lab.enabled=false")
class KnownFlakeLoadWithRedisTest extends KnownFlakeLoadTest {

  @Override
  String name() {
    return "with-redis";
  }
}
