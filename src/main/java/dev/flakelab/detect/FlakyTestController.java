package dev.flakelab.detect;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FlakyTestController {

  private final FlakyTestQuery query;

  public FlakyTestController(FlakyTestQuery query) {
    this.query = query;
  }

  @GetMapping("/api/flaky-tests")
  public List<FlakyTest> flakyTests(@RequestParam String repo) {
    return query.findFlakyTests(repo);
  }
}
