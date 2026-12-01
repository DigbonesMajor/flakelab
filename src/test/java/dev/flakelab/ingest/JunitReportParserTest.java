package dev.flakelab.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class JunitReportParserTest {

  private final JunitReportParser parser = new JunitReportParser();

  @Test
  void readsEveryOutcomeFromASurefireReport() throws Exception {
    List<ReportedTest> tests;
    try (InputStream report =
        getClass().getResourceAsStream("/reports/TEST-dev.example.CheckoutTest.xml")) {
      tests = parser.parse(report);
    }

    assertThat(tests)
        .extracting(ReportedTest::name, ReportedTest::status)
        .containsExactly(
            tuple("appliesDiscountCode", TestStatus.PASSED),
            tuple("chargesCardOnce", TestStatus.FAILED),
            tuple("loadsCart", TestStatus.ERROR),
            tuple("shipsInternationally", TestStatus.SKIPPED));

    ReportedTest failed = tests.get(1);
    assertThat(failed.className()).isEqualTo("dev.example.CheckoutTest");
    assertThat(failed.duration()).isEqualTo(Duration.ofMillis(1204));
    assertThat(failed.failureMessage()).isEqualTo("expected: <1> but was: <2>");
  }

  @Test
  void readsTestSuitesWrapper() {
    String xml =
        """
        <testsuites>
          <testsuite name="a"><testcase classname="A" name="one" time="0.1"/></testsuite>
          <testsuite name="b"><testcase classname="B" name="two" time="1,250.5"/></testsuite>
        </testsuites>
        """;

    List<ReportedTest> tests = parser.parse(stream(xml));

    assertThat(tests).extracting(ReportedTest::className).containsExactly("A", "B");
    assertThat(tests.get(1).duration()).isEqualTo(Duration.ofMillis(1_250_500));
  }

  @Test
  void keepsTheFirstAttemptWhenSurefireRetriedAFailure() {
    String xml =
        """
        <testsuite>
          <testcase classname="A" name="retried" time="0.1">
            <flakyFailure message="expected: &lt;1&gt; but was: &lt;2&gt;" type="AssertionFailedError"/>
          </testcase>
          <testcase classname="A" name="clean" time="0.1"/>
        </testsuite>
        """;

    List<ReportedTest> tests = parser.parse(stream(xml));

    assertThat(tests)
        .extracting(ReportedTest::status, ReportedTest::firstAttempt)
        .containsExactly(
            tuple(TestStatus.PASSED, TestStatus.FAILED),
            tuple(TestStatus.PASSED, TestStatus.PASSED));
  }

  @Test
  void refusesExternalEntities() {
    String xml =
        """
        <?xml version="1.0"?>
        <!DOCTYPE testsuite [<!ENTITY secret SYSTEM "file:///etc/passwd">]>
        <testsuite><testcase classname="A" name="&secret;"/></testsuite>
        """;

    assertThatThrownBy(() -> parser.parse(stream(xml))).isInstanceOf(BadReportException.class);
  }

  @Test
  void rejectsSomethingThatIsNotXml() {
    assertThatThrownBy(() -> parser.parse(stream("{\"tests\": []}")))
        .isInstanceOf(BadReportException.class);
  }

  private static InputStream stream(String xml) {
    return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
  }
}
