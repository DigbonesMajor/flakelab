package dev.flakelab.verdict;

/** The experiments a verdict was based on. Shuffled and polluter search are null if skipped. */
public record ExperimentIds(long isolation, Long shuffled, Long polluterSearch) {}
