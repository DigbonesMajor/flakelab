package dev.flakelab.verdict;

import static org.assertj.core.api.Assertions.assertThat;

import dev.flakelab.lab.SampleRepo;
import dev.flakelab.lab.Suspect;
import dev.flakelab.lab.TestCase;
import java.nio.file.Path;
import java.util.Random;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = {"flakelab.lab.isolation-runs=2", "flakelab.lab.shuffled-runs=8"})
@Testcontainers
class InvestigatorTest {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

  @TempDir static Path upstream;

  private static String repoUrl;
  private static String commitSha;

  @Autowired Investigator investigator;
  @Autowired VerdictStore verdicts;

  @TestConfiguration
  static class FixedSeeds {

    // a fixed sequence of shuffles, so whether the polluter ever runs first doesn't depend on luck
    @Bean
    @Primary
    RandomGenerator fixedSeeds() {
      return new Random(2026);
    }
  }

  @BeforeAll
  static void commitSampleProject() throws Exception {
    commitSha = SampleRepo.createIn(upstream);
    repoUrl = upstream.toUri().toString();
  }

  @Test
  void testThatFailsAloneIsTiming() {
    Verdict verdict =
        investigator.investigate(suspect("dev.example.SampleTest", "failsOnlyTheFirstTime"));

    assertThat(verdict).isEqualTo(new Verdict.Timing(2, 2));
  }

  @Test
  void orderDependentTestNamesThePolluter() {
    Suspect suspect = suspect("dev.example.SharedStateTest", "expectsAnEmptyCache");

    Verdict verdict = investigator.investigate(suspect);

    assertThat(verdict).isInstanceOf(Verdict.OrderDependent.class);
    Verdict.OrderDependent order = (Verdict.OrderDependent) verdict;
    assertThat(order.polluter()).contains("addsToTheCache");
    assertThat(order.candidatePolluters()).containsExactly("addsToTheCache");
    assertThat(
            verdicts.latest(suspect.repo(), "dev.example.SharedStateTest", "expectsAnEmptyCache"))
        .contains(verdict);
  }

  @Test
  void healthyTestIsNotReproduced() {
    Verdict verdict =
        investigator.investigate(suspect("dev.example.SharedStateTest", "readsConfig"));

    assertThat(verdict).isEqualTo(new Verdict.NotReproduced(10));
  }

  private static Suspect suspect(String className, String method) {
    return new Suspect("example/sample", repoUrl, commitSha, new TestCase(className, method));
  }
}
