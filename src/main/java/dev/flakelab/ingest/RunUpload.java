package dev.flakelab.ingest;

import java.util.List;

public record RunUpload(String repo, String commitSha, String ciRunId, List<ReportedTest> tests) {}
