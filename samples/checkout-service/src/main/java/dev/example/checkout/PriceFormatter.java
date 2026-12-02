package dev.example.checkout;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;

public final class PriceFormatter {

  private PriceFormatter() {}

  /** Formats an amount with two decimals, in the JVM's default locale. */
  public static String format(BigDecimal amount) {
    NumberFormat format = NumberFormat.getNumberInstance();
    format.setMinimumFractionDigits(2);
    format.setMaximumFractionDigits(2);
    format.setRoundingMode(RoundingMode.HALF_UP);
    return format.format(amount);
  }
}
