package dev.flakelab.alert;

import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

class EmailChannel implements AlertChannel {

  private final JavaMailSender mail;
  private final AlertProperties properties;

  EmailChannel(JavaMailSender mail, AlertProperties properties) {
    this.mail = mail;
    this.properties = properties;
  }

  @Override
  public void send(Alert alert) throws AlertNotSentException {
    AlertMessage message = AlertMessage.of(alert, properties.window());
    SimpleMailMessage email = new SimpleMailMessage();
    email.setFrom(properties.email().from());
    email.setTo(properties.email().to().toArray(String[]::new));
    email.setSubject(message.subject());
    email.setText(message.body());
    try {
      mail.send(email);
    } catch (MailException e) {
      throw new AlertNotSentException("email", e);
    }
  }
}
