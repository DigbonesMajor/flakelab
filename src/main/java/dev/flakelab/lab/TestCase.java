package dev.flakelab.lab;

import java.util.regex.Pattern;

public record TestCase(String className, String methodName) {

  private static final Pattern CLASS_NAME = Pattern.compile("[\\w$]+(\\.[\\w$]+)*");
  private static final Pattern METHOD_NAME = Pattern.compile("[\\w$]+");

  public TestCase {
    // these end up in Surefire's -Dtest pattern, where , * ! and # have a meaning
    if (!CLASS_NAME.matcher(className).matches()) {
      throw new IllegalArgumentException("Not a Java class name: " + className);
    }
    if (!METHOD_NAME.matcher(methodName).matches()) {
      throw new IllegalArgumentException("Not a Java method name: " + methodName);
    }
  }

  String surefireFilter() {
    return className + "#" + methodName;
  }

  @Override
  public String toString() {
    return surefireFilter();
  }
}
