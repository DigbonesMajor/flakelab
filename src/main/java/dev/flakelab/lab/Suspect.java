package dev.flakelab.lab;

/** A test that passed and failed on the same commit, and the repo to check it out from. */
public record Suspect(String repo, String repoUrl, String commitSha, TestCase test) {}
