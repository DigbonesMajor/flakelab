package dev.flakelab.lab;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import org.springframework.util.FileSystemUtils;

/** A checked-out commit on local disk. Closing it deletes the directory. */
public record Workspace(Path dir, String commitSha) implements AutoCloseable {

  @Override
  public void close() {
    delete(dir);
  }

  static void delete(Path dir) {
    try {
      FileSystemUtils.deleteRecursively(dir);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not delete workspace " + dir, e);
    }
  }
}
