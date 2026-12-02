package dev.flakelab.lab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitCheckoutTest {

  private final Git git = new Git(Duration.ofSeconds(30));

  @TempDir Path upstream;
  @TempDir Path workspaceRoot;

  private GitCheckout checkout;
  private String repoUrl;

  @BeforeEach
  void setUp() {
    checkout =
        new GitCheckout(
            new LabProperties(
                workspaceRoot,
                Duration.ofSeconds(30),
                Duration.ofMinutes(1),
                1,
                1,
                1,
                1,
                1,
                Duration.ZERO));
    repoUrl = upstream.toUri().toString();
    git.run(upstream, "init", "--quiet");
    git.run(upstream, "config", "user.name", "test");
    git.run(upstream, "config", "user.email", "test@example.com");
  }

  @Test
  void checksOutTheRequestedCommitNotTheLatest() throws Exception {
    String first = commit("version", "1");
    commit("version", "2");

    try (Workspace workspace = checkout.checkout(repoUrl, first)) {
      assertThat(workspace.dir().resolve("version")).hasContent("1");
      assertThat(git.run(workspace.dir(), "rev-parse", "HEAD")).isEqualTo(first);
    }
  }

  @Test
  void closingTheWorkspaceDeletesIt() throws Exception {
    String sha = commit("version", "1");

    Workspace workspace = checkout.checkout(repoUrl, sha);
    workspace.close();

    assertThat(workspace.dir()).doesNotExist();
  }

  @Test
  void unknownCommitFailsAndLeavesNothingBehind() throws Exception {
    commit("version", "1");

    assertThatThrownBy(() -> checkout.checkout(repoUrl, "0".repeat(40)))
        .isInstanceOf(CheckoutFailedException.class)
        .hasMessageStartingWith("git fetch failed");
    assertThat(workspaceRoot).isEmptyDirectory();
  }

  @Test
  void rejectsAnAbbreviatedSha() {
    assertThatThrownBy(() -> checkout.checkout(repoUrl, "1a2b3c4"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private String commit(String file, String content) throws Exception {
    Files.writeString(upstream.resolve(file), content);
    git.run(upstream, "add", file);
    git.run(upstream, "commit", "--quiet", "-m", "set " + file + " to " + content);
    return git.run(upstream, "rev-parse", "HEAD");
  }
}
