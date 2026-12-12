package org.pageseeder.berlioz.dev.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.gradle.api.InvalidUserDataException;
import org.junit.jupiter.api.Test;

class DevServerJvmArgumentsTest {

  @Test
  void acceptsConsoleLevelsInAnyCase() {
    assertEquals("quiet", DevServerJvmArguments.consoleLevel("quiet"));
    assertEquals("normal", DevServerJvmArguments.consoleLevel(" Normal "));
    assertEquals("verbose", DevServerJvmArguments.consoleLevel("VERBOSE"));
    assertEquals("legacy", DevServerJvmArguments.consoleLevel("legacy"));
  }

  @Test
  void rejectsOtherConsoleLevels() {
    for (String value : new String[] {"", "silent", null}) {
      InvalidUserDataException ex = assertThrows(InvalidUserDataException.class,
          () -> DevServerJvmArguments.consoleLevel(value));
      assertTrue(ex.getMessage().contains("expected quiet, normal, verbose, legacy"), ex.getMessage());
    }
  }

}
