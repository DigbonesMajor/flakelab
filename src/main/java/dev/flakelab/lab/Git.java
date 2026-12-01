package dev.flakelab.lab;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

final class Git {

  private final Duration timeout;

  Git(Duration timeout) {
    this.timeout = timeout;
  }

  String run(Path dir, String... args) {
    List<String> command = new ArrayList<>();
    command.add("git");
    command.addAll(List.of(args));

    Subprocess.Result result;
    try {
      result = Subprocess.run(dir, command, timeout);
    } catch (IOException e) {
      throw new CheckoutFailedException("Could not run git " + args[0], e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new CheckoutFailedException("Interrupted while running git " + args[0], e);
    }

    if (result.timedOut()) {
      throw new CheckoutFailedException("git " + args[0] + " timed out after " + timeout);
    }
    if (!result.succeeded()) {
      throw new CheckoutFailedException("git " + args[0] + " failed: " + result.output().strip());
    }
    return result.output().strip();
  }
}
