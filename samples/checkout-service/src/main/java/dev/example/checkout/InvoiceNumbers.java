package dev.example.checkout;

import java.util.Locale;

public final class InvoiceNumbers {

  private InvoiceNumbers() {}

  /** The invoice number for the current tenant, for example {@code ACME-000042}. */
  public static String format(int sequence) {
    return "%s-%06d".formatted(TenantContext.current().toUpperCase(Locale.ROOT), sequence);
  }
}
