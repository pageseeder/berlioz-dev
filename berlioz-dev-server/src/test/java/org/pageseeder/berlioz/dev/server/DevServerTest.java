package org.pageseeder.berlioz.dev.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.BindException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DevServerTest {

  @AfterEach
  void colorsOff() {
    Console.setEnabled(false);
  }

  @Test
  void reportsTakenPortInRedWithItsOwner() {
    Console.setEnabled(true);
    Exception ex = new IOException("Failed to bind", new BindException("Address already in use"));
    String report = DevServer.startupFailure(ex, Map.of(8080, "HTTP"), port -> List.of("java (pid 42)"));
    assertTrue(report.contains("\u001B[31m[ERROR] Unable to start the Berlioz dev server: Address already in use\u001B[0m"), report);
    assertTrue(report.contains("  8080 (HTTP) is held by java (pid 42)\n"), report);
    assertFalse(report.contains("\tat "), report);
  }

  @Test
  void reportsInvalidOptionByItsMessage() {
    String report = DevServer.startupFailure(new DevServer.InvalidOptionException("WAR file not found: /x.war"), Map.of(),
        port -> List.of());
    assertTrue(report.contains("[ERROR] Unable to start the Berlioz dev server: WAR file not found: /x.war\n"), report);
    assertFalse(report.contains("\tat "), report);
    assertFalse(report.contains("\u001B["), report);
  }

  @Test
  void reportsIllegalArgumentFromJettyWithStackTrace() {
    // Not an option of the launcher: e.g. thrown by Jetty or a listener of the web application
    String report = DevServer.startupFailure(new IllegalArgumentException("Bad context path"), Map.of(),
        port -> List.of());
    assertTrue(report.contains("[ERROR] Unable to start the Berlioz dev server: java.lang.IllegalArgumentException: Bad context path"), report);
    assertTrue(report.contains("\tat "), report);
  }

  @Test
  void reportsUnexpectedFailureWithStackTraceInGray() {
    Console.setEnabled(true);
    String report = DevServer.startupFailure(new IOException("keytool failed"), Map.of(), port -> List.of());
    assertTrue(report.contains("\u001B[31m[ERROR] Unable to start the Berlioz dev server: java.io.IOException: keytool failed\u001B[0m"), report);
    assertTrue(report.contains("\u001B[90m\tat "), report);
  }

}
