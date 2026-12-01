package dev.flakelab.lab;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class GitCheckout {

  private static final Pattern FULL_SHA = Pattern.compile("[0-9a-f]{40}");

  private final Path workspaceRoot;
  private final Git git;

  public GitCheckout(LabProperties properties) {
    this.workspaceRoot = properties.workspaceRoot();
    this.git = new Git(properties.gitTimeout());
  }

  /**
   * Checks out one commit into a fresh directory under the workspace root. Only that commit is
   * fetched, so the cost doesn't grow with the repo's history. The caller must close the workspace.
   */
  public Workspace checkout(String repoUrl, String commitSha) {
    if (!FULL_SHA.matcher(commitSha).matches()) {
      throw new IllegalArgumentException("Expected a full 40 character commit SHA: " + commitSha);
    }
    if (repoUrl.startsWith("-")) {
      throw new IllegalArgumentException("Not a repository URL: " + repoUrl);
    }

    Path dir = createWorkspaceDir(commitSha);
    try {
      git.run(dir, "init", "--quiet");
      git.run(dir, "remote", "add", "origin", repoUrl);
      git.run(dir, "fetch", "--quiet", "--depth=1", "origin", commitSha);
      git.run(dir, "checkout", "--quiet", "--detach", "FETCH_HEAD");
      return new Workspace(dir, commitSha);
    } catch (RuntimeException e) {
      Workspace.delete(dir);
      throw e;
    }
  }

  private Path createWorkspaceDir(String commitSha) {
    try {
      Files.createDirectories(workspaceRoot);
      return Files.createTempDirectory(workspaceRoot, commitSha.substring(0, 12) + "-");
    } catch (IOException e) {
      throw new UncheckedIOException("Could not create a workspace under " + workspaceRoot, e);
    }
  }
}
