package dev.flakelab.ingest;

import java.util.List;

/** One CI run's results as uploaded: where it ran, and every test case across its reports. */
public record RunUpload(String repo, String commitSha, String ciRunId, List<ReportedTest> tests) {}
