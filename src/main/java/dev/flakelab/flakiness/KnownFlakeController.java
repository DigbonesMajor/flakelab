package dev.flakelab.flakiness;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class KnownFlakeController {

  private final KnownFlakes knownFlakes;

  public KnownFlakeController(KnownFlakes knownFlakes) {
    this.knownFlakes = knownFlakes;
  }

  @GetMapping("/api/known-flakes")
  public KnownFlake knownFlake(
      @RequestParam String repo, @RequestParam String className, @RequestParam String testName) {
    return knownFlakes.lookup(repo, className, testName);
  }
}
