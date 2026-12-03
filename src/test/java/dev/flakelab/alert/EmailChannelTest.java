package dev.flakelab.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

class EmailChannelTest {

  private final JavaMailSender mail = mock();
  private final EmailChannel channel =
      new EmailChannel(
          mail,
          new AlertProperties(
              3,
              Duration.ofDays(7),
              20,
              8,
              Duration.ofMinutes(1),
              null,
              new AlertProperties.Email("flakelab@acme.com", List.of("qa@acme.com"))));

  private final Alert alert =
      new Alert(1, "acme/payments", "dev.example.CheckoutTest", "chargesCardOnce", 3, null);

  @Test
  void mailsTheConfiguredRecipients() throws Exception {
    channel.send(alert);

    var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
    verify(mail).send(sent.capture());
    assertThat(sent.getValue().getTo()).containsExactly("qa@acme.com");
    assertThat(sent.getValue().getSubject())
        .isEqualTo("Flaky test in acme/payments: dev.example.CheckoutTest#chargesCardOnce");
    assertThat(sent.getValue().getText())
        .isEqualTo(
            "dev.example.CheckoutTest#chargesCardOnce in acme/payments was flaky on 3 commits in"
                + " the last 7 days. The rerun lab hasn't finished with it yet.");
  }

  @Test
  void mailServerFailureIsReported() {
    doThrow(new MailSendException("connection refused"))
        .when(mail)
        .send(any(SimpleMailMessage.class));

    assertThatThrownBy(() -> channel.send(alert)).isInstanceOf(AlertNotSentException.class);
  }
}
