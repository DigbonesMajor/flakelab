package dev.example;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SharedStateTest {

  private static final List<String> cache = new ArrayList<>();

  @Test
  void addsToTheCache() {
    cache.add("leftover");
  }

  @Test
  void expectsAnEmptyCache() {
    assertTrue(cache.isEmpty(), "cache has " + cache);
  }

  @Test
  void readsConfig() {}

  @Test
  void parsesDates() {}

  @Test
  void formatsMoney() {}
}
