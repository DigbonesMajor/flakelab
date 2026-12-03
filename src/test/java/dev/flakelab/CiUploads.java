package dev.flakelab;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

/** Uploads one-test CI runs, for tests that need a test to turn flaky on a few commits. */
public record CiUploads(MockMvc mvc, String repo) {

  public static final String CLASS_NAME = "dev.example.CheckoutTest";

  public void flakyOn(String commit, String testName) throws Exception {
    upload(commit + "-pass", commit, testName, true);
    upload(commit + "-fail", commit, testName, false);
  }

  public void upload(String runId, String commit, String testName, boolean passed)
      throws Exception {
    String failure = passed ? "" : "<failure message=\"expected: &lt;1&gt; but was: &lt;2&gt;\"/>";
    String report =
        """
        <testsuite>
          <testcase classname="%s" name="%s" time="0.4">%s</testcase>
        </testsuite>
        """
            .formatted(CLASS_NAME, testName, failure);
    mvc.perform(
            multipart("/api/runs")
                .file(
                    new MockMultipartFile(
                        "reports", "TEST-A.xml", "application/xml", report.getBytes()))
                .param("repo", repo)
                .param("commit", commit)
                .param("runId", runId))
        .andExpect(status().isAccepted());
  }
}
