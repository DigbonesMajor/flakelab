package dev.example.checkout;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class PriceFormatterTest {

  @Test
  void formatsWholeAmountsWithCents() {
    assertEquals("5.00", PriceFormatter.format(new BigDecimal("5")));
  }

  @Test
  void formatsThousands() {
    assertEquals("1,234.50", PriceFormatter.format(new BigDecimal("1234.5")));
  }

  @Test
  void roundsHalfUpToCents() {
    assertEquals("2.35", PriceFormatter.format(new BigDecimal("2.345")));
  }

  @Test
  void formatsZero() {
    assertEquals("0.00", PriceFormatter.format(BigDecimal.ZERO));
  }

  @Test
  void formatsForGermanCustomers() {
    // the bug: changes the default locale for the whole JVM and never puts it back
    Locale.setDefault(Locale.GERMANY);

    assertEquals("1.234,50", PriceFormatter.format(new BigDecimal("1234.5")));
  }

  @Test
  void formatsLargeOrders() {
    assertEquals("1,000,000.00", PriceFormatter.format(new BigDecimal("1000000")));
  }
}
