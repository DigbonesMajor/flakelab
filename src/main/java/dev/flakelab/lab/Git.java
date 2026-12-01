package dev.flakelab.lab;

import static java.util.concurrent.TimeUnit.MILLISECONDS;

import java.io.IOException;
import java.nio.file.Files;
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

    Path output = null;
    try {
      // a file rather than a pipe, so a git that hangs can't also block us reading its output
      output = Files.createTempFile("git-", ".log");
      ProcessBuilder builder =
          new ProcessBuilder(command)
              .directory(dir.toFile())
              .redirectErrorStream(true)
              .redirectOutput(output.toFile());
      builder.environment().put("GIT_TERMINAL_PROMPT", "0");
      Process process = builder.start();

      if (!process.waitFor(timeout.toMillis(), MILLISECONDS)) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        throw new CheckoutFailedException("git " + args[0] + " timed out after " + timeout);
      }
      String log = Files.readString(output).strip();
      if (process.exitValue() != 0) {
        throw new CheckoutFailedException("git " + args[0] + " failed: " + log);
      }
      return log;
    } catch (IOException e) {
      throw new CheckoutFailedException("Could not run git " + args[0], e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new CheckoutFailedException("Interrupted while running git " + args[0], e);
    } finally {
      if (output != null) {
        output.toFile().delete();
      }
    }
  }
}
