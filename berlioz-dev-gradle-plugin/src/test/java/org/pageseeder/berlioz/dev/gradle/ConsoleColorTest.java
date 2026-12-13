package org.pageseeder.berlioz.dev.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.gradle.api.InvalidUserDataException;
import org.junit.jupiter.api.Test;

class ConsoleColorTest {

  @Test
  void resolvesAutoFromEnvironmentThenConsole() {
    assertEquals("always", ConsoleColor.resolve("auto", null, "xterm-256color", "Rich"));
    assertEquals("always", ConsoleColor.resolve("auto", null, null, "Auto"));
    assertEquals("always", ConsoleColor.resolve("auto", null, null, "Verbose"));
    assertEquals("always", ConsoleColor.resolve("auto", null, null, "Colored"));
    assertEquals("always", ConsoleColor.resolve("auto", "", null, "Rich"));
    assertEquals("never", ConsoleColor.resolve("auto", null, null, "Plain"));
    assertEquals("never", ConsoleColor.resolve("auto", "1", null, "Rich"));
    assertEquals("never", ConsoleColor.resolve("auto", null, "dumb", "Rich"));
  }

  @Test
  void explicitValuesWin() {
    assertEquals("always", ConsoleColor.resolve("always", "1", "dumb", "Plain"));
    assertEquals("always", ConsoleColor.resolve(" ALWAYS ", null, null, "Plain"));
    assertEquals("never", ConsoleColor.resolve("Never", null, null, "Rich"));
  }

  @Test
  void stylesCodeInLavenderWhenColored() {
    assertEquals("\u001B[38;5;147mBERLIOZ_MODE\u001B[0m", ConsoleColor.code("BERLIOZ_MODE", true));
    assertEquals("BERLIOZ_MODE", ConsoleColor.code("BERLIOZ_MODE", false));
  }

  @Test
  void stylesEachLineAndResumesAfterACode() {
    String warning = ConsoleColor.warning("\n[WARNING] Missing: " + ConsoleColor.code("A", true) + "\nSet them\n", true);
    assertEquals("\n\u001B[33m[WARNING] Missing: \u001B[38;5;147mA\u001B[0m\u001B[33m\u001B[0m\n\u001B[33mSet them\u001B[0m\n",
        warning);
    assertEquals("\u001B[90mstopped\u001B[0m", ConsoleColor.detail("stopped", true));
    assertEquals("a\nb", ConsoleColor.warning("a\nb", false));
  }

  @Test
  void rejectsOtherValues() {
    InvalidUserDataException ex = assertThrows(InvalidUserDataException.class,
        () -> ConsoleColor.resolve("yes", null, null, "Rich"));
    assertTrue(ex.getMessage().contains("expected auto, always, never"), ex.getMessage());
  }

}
