package dev.flakelab.verdict;

/** The experiments a verdict was based on. All but isolation are null if skipped. */
public record ExperimentIds(long isolation, Long shuffled, Long polluterSearch, Long parallel) {}
