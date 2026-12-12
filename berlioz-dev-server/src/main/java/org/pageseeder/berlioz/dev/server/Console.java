package org.pageseeder.berlioz.dev.server;

/**
 * Colors of the launcher's console output, decided by the plugin ({@code --color}) since the
 * server JVM only sees pipes to Gradle and cannot tell whether a person is watching.
 *
 * <p>Only the basic ANSI colors are used, so that terminal themes can adjust them, and each line
 * is styled on its own, the style being reset before each line break: IntelliJ and Gradle split
 * the output into lines, and a style spanning several lines would leak into the next ones.
 *
 * <p>When colors are off (the default), the styling methods return the text unchanged.
 */
final class Console {

  private static final String RESET = "\u001B[0m";

  private static final String GREEN = "\u001B[32m";

  private static final String BOLD = "\u001B[1m";

  private static final String YELLOW = "\u001B[33m";

  private static final String RED = "\u001B[31m";

  private static final String GRAY = "\u001B[90m";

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

  /** {@return the text in green: the server is ready} */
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

  /** Prints {@code [WARNING] message} on standard error, in {@link #warning(String) yellow}. */
  static void warn(String message) {
    System.err.println(warning("[WARNING] " + message));
  }

  /**
   * Wraps each line of the text in the given SGR code and a reset, leaving line breaks (and empty
   * lines) outside any style; returns the text unchanged when colors are off.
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
      if (lineEnd > start) styled.append(code).append(text, start, lineEnd).append(RESET);
      styled.append(text, lineEnd, end);
      if (end == text.length()) break;
      styled.append('\n');
      start = end + 1;
    }
    return styled.toString();
  }

}
