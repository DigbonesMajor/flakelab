package dev.example.checkout;

/** The tenant whose request is being handled. Set at the start of a request, cleared at the end. */
public final class TenantContext {

  // the bug: one value for the whole JVM, where each thread needs its own (a ThreadLocal)
  private static volatile String tenant;

  private TenantContext() {}

  public static void set(String tenant) {
    TenantContext.tenant = tenant;
  }

  public static String current() {
    if (tenant == null) {
      throw new IllegalStateException("No tenant set");
    }
    return tenant;
  }

  public static void clear() {
    tenant = null;
  }
}
