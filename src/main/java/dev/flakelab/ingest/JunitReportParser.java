package dev.flakelab.ingest;

import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.springframework.stereotype.Component;

/**
 * Reads the JUnit XML format written by Surefire, Gradle and most CI tools. Accepts either a single
 * {@code <testsuite>} or a {@code <testsuites>} wrapper.
 */
@Component
public class JunitReportParser {

  private final XMLInputFactory xmlInputFactory;

  public JunitReportParser() {
    xmlInputFactory = XMLInputFactory.newFactory();
    // reports come from outside, so no DTDs or external entities
    xmlInputFactory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    xmlInputFactory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
  }

  public List<ReportedTest> parse(InputStream report) {
    try {
      XMLStreamReader xml = xmlInputFactory.createXMLStreamReader(report);
      try {
        return readTestCases(xml);
      } finally {
        xml.close();
      }
    } catch (XMLStreamException | IllegalArgumentException e) {
      throw new BadReportException("Not a readable JUnit XML report: " + e.getMessage(), e);
    }
  }

  private List<ReportedTest> readTestCases(XMLStreamReader xml) throws XMLStreamException {
    List<ReportedTest> tests = new ArrayList<>();
    while (xml.hasNext()) {
      if (xml.next() == XMLStreamConstants.START_ELEMENT && xml.getLocalName().equals("testcase")) {
        tests.add(readTestCase(xml));
      }
    }
    return tests;
  }

  private ReportedTest readTestCase(XMLStreamReader xml) throws XMLStreamException {
    String className = xml.getAttributeValue(null, "classname");
    String name = xml.getAttributeValue(null, "name");
    Duration duration = parseSeconds(xml.getAttributeValue(null, "time"));

    TestStatus status = TestStatus.PASSED;
    TestStatus failedFirst = null;
    String failureMessage = null;

    int depth = 1;
    while (depth > 0) {
      int event = xml.next();
      if (event == XMLStreamConstants.START_ELEMENT) {
        depth++;
        switch (xml.getLocalName()) {
          case "failure" -> {
            status = TestStatus.FAILED;
            failureMessage = xml.getAttributeValue(null, "message");
          }
          case "error" -> {
            status = TestStatus.ERROR;
            failureMessage = xml.getAttributeValue(null, "message");
          }
          case "skipped" -> status = TestStatus.SKIPPED;
          case "flakyFailure" -> failedFirst = TestStatus.FAILED;
          case "flakyError" -> failedFirst = TestStatus.ERROR;
          default -> {}
        }
      } else if (event == XMLStreamConstants.END_ELEMENT) {
        depth--;
      }
    }

    TestStatus firstAttempt = failedFirst != null ? failedFirst : status;
    return new ReportedTest(className, name, status, firstAttempt, duration, failureMessage);
  }

  private static Duration parseSeconds(String time) {
    if (time == null || time.isBlank()) {
      return Duration.ZERO;
    }
    // some tools write "1,234.5" for long-running suites
    double seconds = Double.parseDouble(time.replace(",", ""));
    return Duration.ofNanos(Math.round(seconds * 1_000_000_000));
  }
}
