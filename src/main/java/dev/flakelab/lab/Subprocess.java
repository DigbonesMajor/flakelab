package dev.flakelab.lab;

import static java.util.concurrent.TimeUnit.MILLISECONDS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

final class Subprocess {

  record Result(boolean timedOut, int exitCode, String output) {

    boolean succeeded() {
      return !timedOut && exitCode == 0;
    }
  }

  private Subprocess() {}

  /** Runs a command and kills it, together with any processes it started, once it overruns. */
  static Result run(Path dir, List<String> command, Duration timeout)
      throws IOException, InterruptedException {
    // a file rather than a pipe, so a process that hangs can't also block us reading its output
    Path output = Files.createTempFile("flakelab-", ".log");
    try {
      ProcessBuilder builder =
          new ProcessBuilder(command)
              .directory(dir.toFile())
              .redirectErrorStream(true)
              .redirectOutput(output.toFile());
      builder.environment().put("GIT_TERMINAL_PROMPT", "0");
      Process process = builder.start();

      if (!process.waitFor(timeout.toMillis(), MILLISECONDS)) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly().waitFor();
        return new Result(true, -1, Files.readString(output));
      }
      return new Result(false, process.exitValue(), Files.readString(output));
    } finally {
      Files.deleteIfExists(output);
    }
  }
}
