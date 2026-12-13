package org.pageseeder.berlioz.dev.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class LoadEnvActionTest {

  @Test
  void listsNamesPlainWithoutColors() {
    assertEquals("A, B", LoadEnvAction.names(List.of("A", "B"), false));
    assertEquals("", LoadEnvAction.names(List.of(), false));
  }

  @Test
  void listsEachNameInLavenderWithColors() {
    assertEquals("\u001B[38;5;147mA\u001B[0m, \u001B[38;5;147mB\u001B[0m", LoadEnvAction.names(List.of("A", "B"), true));
  }

}
