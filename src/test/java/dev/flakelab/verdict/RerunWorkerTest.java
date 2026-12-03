package dev.flakelab.verdict;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.flakelab.detect.SuspectFound;
import dev.flakelab.detect.SuspectStore;
import dev.flakelab.lab.LabProperties;
import dev.flakelab.lab.Suspect;
import dev.flakelab.lab.TestCase;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class RerunWorkerTest {

  private final Investigator investigator = mock();
  private final SuspectStore suspects = mock();
  private final ApplicationEventPublisher changes = mock();
  private final LabProperties lab =
      new LabProperties(
          null,
          Duration.ofMinutes(5),
          Duration.ofMinutes(10),
          20,
          20,
          20,
          20,
          8,
          Duration.ofMinutes(30));

  private final RerunWorker worker =
      new RerunWorker(investigator, suspects, lab, changes, "https://git.example.com/{repo}.git");

  private final SuspectFound found =
      new SuspectFound(7, "acme/payments", "9f2c1e7", "dev.example.CheckoutTest", "loadsCart");

  @Test
  void investigatesTheSuspectAndMarksIt() {
    worker.investigate(found);

    verify(investigator)
        .investigate(
            new Suspect(
                "acme/payments",
                "https://git.example.com/acme/payments.git",
                "9f2c1e7",
                new TestCase("dev.example.CheckoutTest", "loadsCart")));
    verify(suspects).markInvestigated(7);
  }

  @Test
  void suspectDeliveredAgainIsNotInvestigatedTwice() {
    when(suspects.isInvestigated(7)).thenReturn(true);

    worker.investigate(found);

    verify(investigator, never()).investigate(any());
  }
}
