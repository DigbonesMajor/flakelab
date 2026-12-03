package dev.example.checkout;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class InvoiceNumbersTest {

  @AfterEach
  void clearTenant() {
    TenantContext.clear();
  }

  @Test
  void padsTheSequence() {
    TenantContext.set("acme");

    assertEquals("ACME-000042", InvoiceNumbers.format(42));
  }

  @Test
  void numbersAMonthOfAcmeInvoices() {
    assertNumbersAMonthOfInvoices("acme", "ACME");
  }

  @Test
  void numbersAMonthOfGlobexInvoices() {
    assertNumbersAMonthOfInvoices("globex", "GLOBEX");
  }

  @Test
  void numbersAMonthOfInitechInvoices() {
    assertNumbersAMonthOfInvoices("initech", "INITECH");
  }

  private static void assertNumbersAMonthOfInvoices(String tenant, String prefix) {
    TenantContext.set(tenant);

    for (int sequence = 1; sequence <= 20_000; sequence++) {
      assertEquals(prefix + "-%06d".formatted(sequence), InvoiceNumbers.format(sequence));
    }
  }
}
