package dev.flakelab.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(RunUploadController.class)
@Import(JunitReportParser.class)
class RunUploadControllerTest {

  @Autowired MockMvc mvc;

  @MockitoBean RunStore runStore;

  @Test
  void combinesAllReportsOfARunIntoOneUpload() throws Exception {
    mvc.perform(
            multipart("/api/runs")
                .file(
                    report(
                        "TEST-A.xml",
                        "<testsuite><testcase classname=\"A\" name=\"one\"/></testsuite>"))
                .file(
                    report(
                        "TEST-B.xml",
                        "<testsuite><testcase classname=\"B\" name=\"two\"/></testsuite>"))
                .param("repo", "acme/payments")
                .param("commit", "9f2c1e7")
                .param("runId", "1234"))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.tests").value(2));

    ArgumentCaptor<RunUpload> saved = ArgumentCaptor.forClass(RunUpload.class);
    verify(runStore).save(saved.capture());
    assertThat(saved.getValue().commitSha()).isEqualTo("9f2c1e7");
    assertThat(saved.getValue().tests())
        .extracting(ReportedTest::className)
        .containsExactly("A", "B");
  }

  @Test
  void badReportIsAClientError() throws Exception {
    mvc.perform(
            multipart("/api/runs")
                .file(report("TEST-A.xml", "<testsuite><testcase"))
                .param("repo", "acme/payments")
                .param("commit", "9f2c1e7")
                .param("runId", "1234"))
        .andExpect(status().isBadRequest());
  }

  private static MockMultipartFile report(String filename, String xml) {
    return new MockMultipartFile("reports", filename, "application/xml", xml.getBytes());
  }
}
