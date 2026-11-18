package dev.flakelab.ingest;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * CI posts every JUnit XML file from one run in a single multipart request:
 *
 * <pre>
 * curl -F repo=acme/payments -F commit=$GIT_SHA -F runId=$CI_JOB_ID \
 *      $(for f in target/surefire-reports/TEST-*.xml; do echo -F reports=@$f; done) \
 *      http://localhost:8080/api/runs
 * </pre>
 */
@RestController
public class RunUploadController {

  private final JunitReportParser parser;
  private final RunStore runStore;

  public RunUploadController(JunitReportParser parser, RunStore runStore) {
    this.parser = parser;
    this.runStore = runStore;
  }

  @PostMapping(path = "/api/runs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, Integer> upload(
      @RequestParam String repo,
      @RequestParam String commit,
      @RequestParam String runId,
      @RequestPart List<MultipartFile> reports)
      throws IOException {
    List<ReportedTest> tests = new ArrayList<>();
    for (MultipartFile report : reports) {
      try (InputStream in = report.getInputStream()) {
        tests.addAll(parser.parse(in));
      }
    }

    runStore.save(new RunUpload(repo, commit, runId, tests));
    return Map.of("tests", tests.size());
  }

  @ExceptionHandler(BadReportException.class)
  ProblemDetail badReport(BadReportException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
  }
}
