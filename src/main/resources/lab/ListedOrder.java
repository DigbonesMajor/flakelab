package flakelab.replay;

import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.MethodOrdererContext;

public class ListedOrder implements MethodOrderer {

  @Override
  public void orderMethods(MethodOrdererContext context) {
    List<String> order = List.of(System.getProperty("flakelab.order", "").split(","));
    context
        .getMethodDescriptors()
        .sort(Comparator.comparingInt(method -> order.indexOf(method.getMethod().getName())));
  }
}
