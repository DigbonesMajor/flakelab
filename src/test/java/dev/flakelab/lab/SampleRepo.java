package dev.flakelab.lab;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.util.FileSystemUtils;

/** A git repo holding the Maven project in src/test/resources/sample-project, in one commit. */
public final class SampleRepo {

  private SampleRepo() {}

  /**
   * @return the commit's SHA
   */
  public static String createIn(Path dir) throws IOException {
    FileSystemUtils.copyRecursively(Path.of("src/test/resources/sample-project"), dir);
    Git git = new Git(Duration.ofSeconds(30));
    git.run(dir, "init", "--quiet");
    git.run(dir, "config", "user.name", "test");
    git.run(dir, "config", "user.email", "test@example.com");
    git.run(dir, "add", ".");
    git.run(dir, "commit", "--quiet", "-m", "sample project");
    return git.run(dir, "rev-parse", "HEAD");
  }
}
