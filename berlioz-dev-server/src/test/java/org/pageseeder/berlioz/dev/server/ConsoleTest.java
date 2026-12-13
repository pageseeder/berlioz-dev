package org.pageseeder.berlioz.dev.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ConsoleTest {

  @AfterEach
  void colorsOff() {
    Console.setEnabled(false);
  }

  @Test
  void leavesTextUnchangedWhenOff() {
    Console.setEnabled(false);
    assertEquals("started", Console.success("started"));
    assertEquals("a\nb", Console.warning("a\nb"));
    assertEquals("x", Console.error("x"));
    assertEquals("x", Console.link("x"));
    assertEquals("x", Console.detail("x"));
    assertEquals("forwarded", Console.code("forwarded"));
  }

  @Test
  void wrapsAndResetsWhenOn() {
    Console.setEnabled(true);
    assertEquals("\u001B[92mstarted\u001B[0m", Console.success("started"));
    assertEquals("\u001B[1mhttp://localhost:8080/\u001B[0m", Console.link("http://localhost:8080/"));
    assertEquals("\u001B[33m[WARNING] x\u001B[0m", Console.warning("[WARNING] x"));
    assertEquals("\u001B[31mx\u001B[0m", Console.error("x"));
    assertEquals("\u001B[90mx\u001B[0m", Console.detail("x"));
    assertEquals("", Console.warning(""));
    assertEquals("\u001B[38;5;147mforwarded\u001B[0m", Console.code("forwarded"));
  }

  @Test
  void resumesTheLineStyleAfterACode() {
    Console.setEnabled(true);
    assertEquals("\u001B[90mJetty modules: \u001B[38;5;147ma\u001B[0m\u001B[90m, \u001B[38;5;147mb\u001B[0m\u001B[90m\u001B[0m",
        Console.detail("Jetty modules: " + Console.code("a") + ", " + Console.code("b")));
  }

  @Test
  void neverStylesAcrossLineBreaks() {
    Console.setEnabled(true);
    String styled = Console.warning("first\n  second\n\nlast\n");
    assertEquals("\u001B[33mfirst\u001B[0m\n\u001B[33m  second\u001B[0m\n\n\u001B[33mlast\u001B[0m\n", styled);
    for (String line : styled.split("\n")) {
      assertTrue(line.isEmpty() || line.endsWith("\u001B[0m"), line);
    }
    assertEquals("\u001B[31ma\u001B[0m\r\n\u001B[31mb\u001B[0m", Console.error("a\r\nb"));
  }

  @Test
  void parsesColorOption() {
    assertFalse(DevServer.parseColor(null));
    assertFalse(DevServer.parseColor("never"));
    assertTrue(DevServer.parseColor("always"));
    IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> DevServer.parseColor("auto"));
    assertTrue(ex.getMessage().contains("--color=always or --color=never"), ex.getMessage());
  }

}
