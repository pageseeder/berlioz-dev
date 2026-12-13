package org.pageseeder.berlioz.dev.server;

import java.io.PrintStream;

/**
 * Colors of the launcher's console output, decided by the plugin ({@code --color}) since the
 * server JVM only sees pipes to Gradle and cannot tell whether a person is watching.
 *
 * <p>The colors are Berlioz's ({@code ConsoleStyle}), so the whole local console reads as one
 * system: the basic ANSI colors, which terminal themes can adjust, bright green as Berlioz uses
 * for success, and lavender (256-color) for names and values, such as a Jetty module or a
 * parameter name; paths are left plain, to keep long lines readable. Each line is styled on its
 * own, the style being reset before each line break: IntelliJ and Gradle split the output into
 * lines, and a style spanning several lines would leak into the next ones. A name in a styled
 * line ({@link #code(Object)}) returns to the line's style after it.
 *
 * <p>When colors are off (the default), the styling methods return the text unchanged.
 *
 * <p>The launcher's output goes through this class: it is the developer's console, read in the
 * Gradle task's output, not a log, so it is written to the standard streams.
 */
@SuppressWarnings("java:S106")
final class Console {

  private static final String RESET = "\u001B[0m";

  private static final String GREEN = "\u001B[92m";

  private static final String BOLD = "\u001B[1m";

  private static final String YELLOW = "\u001B[33m";

  private static final String RED = "\u001B[31m";

  private static final String GRAY = "\u001B[90m";

  private static final String LAVENDER = "\u001B[38;5;147m";

  private static volatile boolean enabled;

  private Console() {
  }

  /** Turns colors on or off; set once at startup, before any output. */
  static void setEnabled(boolean on) {
    enabled = on;
  }

  /** {@return whether colors are on} */
  static boolean isEnabled() {
    return enabled;
  }

  /** {@return the text in bright green: the server is ready} */
  static String success(String text) {
    return style(GREEN, text);
  }

  /** {@return the text in bold: a URL to open} */
  static String link(String text) {
    return style(BOLD, text);
  }

  /** {@return the text in yellow: a warning} */
  static String warning(String text) {
    return style(YELLOW, text);
  }

  /** {@return the text in red: an error} */
  static String error(String text) {
    return style(RED, text);
  }

  /** {@return the text in bright black (gray): details that are worth less attention} */
  static String detail(String text) {
    return style(GRAY, text);
  }

  /** {@return the text in lavender: a name or value, such as a module, parameter or thread name} */
  static String code(Object text) {
    return style(LAVENDER, String.valueOf(text));
  }

  /** Prints {@code [WARNING] message} on standard error, in {@link #warning(String) yellow}. */
  static void warn(String message) {
    printError(warning("[WARNING] " + message));
  }

  /** Prints the text, followed by a line break, on standard output. */
  static void print(String text) {
    System.out.println(text);
  }

  /** Prints the text, followed by a line break, on standard error. */
  static void printError(String text) {
    System.err.println(text);
  }

  /** {@return standard error, for output that is not written through this class} */
  static PrintStream stderr() {
    return System.err;
  }

  /**
   * Wraps each line of the text in the given SGR code and a reset, leaving line breaks (and empty
   * lines) outside any style; returns the text unchanged when colors are off.
   *
   * <p>A reset inside a line, after a {@link #code(Object) name}, is followed by the code again,
   * so the rest of the line keeps its style.
   */
  static String style(String code, String text) {
    if (!enabled || text == null || text.isEmpty()) return text;
    StringBuilder styled = new StringBuilder(text.length() + 16);
    int start = 0;
    while (start <= text.length()) {
      int end = text.indexOf('\n', start);
      if (end < 0) end = text.length();
      // Keep a carriage return of a CRLF line break outside the style too
      int lineEnd = end > start && text.charAt(end - 1) == '\r' ? end - 1 : end;
      if (lineEnd > start) {
        styled.append(code).append(text.substring(start, lineEnd).replace(RESET, RESET + code)).append(RESET);
      }
      styled.append(text, lineEnd, end);
      if (end == text.length()) break;
      styled.append('\n');
      start = end + 1;
    }
    return styled.toString();
  }

}
