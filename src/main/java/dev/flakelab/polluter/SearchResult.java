package dev.flakelab.polluter;

import java.util.List;

public sealed interface SearchResult {

  int runs();

  /** Running this test right before the victim makes it fail. */
  record Found(String polluter, int runs) implements SearchResult {}

  /** These tests together break the victim, but no single one of them does. */
  record NoSinglePolluter(List<String> failingTogether, int runs) implements SearchResult {}

  /** The budget ran out while the failing set was still this big. */
  record OutOfBudget(List<String> narrowedTo, int runs) implements SearchResult {}

  /** Replaying the failing order didn't fail this time, so there was nothing to narrow. */
  record NotReplayed(int runs) implements SearchResult {}
}
