package dev.flakelab.verdict;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class VerdictController {

  private final VerdictStore verdicts;

  public VerdictController(VerdictStore verdicts) {
    this.verdicts = verdicts;
  }

  @GetMapping("/api/verdicts/latest")
  public ResponseEntity<VerdictView> latest(
      @RequestParam String repo, @RequestParam String className, @RequestParam String testName) {
    return ResponseEntity.of(verdicts.latest(repo, className, testName).map(VerdictView::of));
  }
}
