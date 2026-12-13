package org.pageseeder.berlioz.dev.server;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.jetty.logging.JettyLoggerFactory;
import org.eclipse.jetty.logging.StdErrAppender;
import org.slf4j.ILoggerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Redirects the logs of Jetty (jetty-slf4j-impl, which writes to standard error) to a file, so
 * that they are not mixed with the output of the web application; warnings and errors, with
 * their stack traces, are still printed on standard error. Without a file, they stay on standard
 * error, warnings and errors colored like the launcher's.
 *
 * <p>Only the server's own logging is affected: a web application with its own SLF4J binding in
 * WEB-INF/lib (e.g. Logback) keeps logging to the console.
 */
final class JettyLog {

  /**
   * The level in the header of an entry formatted by {@link StdErrAppender}, e.g.
   * {@code 2026-11-26 17:54:53.746:WARN :oejs.Server:main: message}; the first match is the level,
   * a marker in the message itself comes after it.
   */
  private static final Pattern LEVEL = Pattern.compile(":(TRACE|DEBUG|INFO |WARN |ERROR):");

  private JettyLog() {
  }

  /**
   * Sends the Jetty logs to the given file, emptied first, and their warnings and errors to the
   * given console too; returns whether it could be done (false when Jetty does not use
   * jetty-slf4j-impl, e.g. another SLF4J binding is on the launcher classpath).
   */
  static boolean redirectTo(Path file, PrintStream console) throws IOException {
    StdErrAppender appender = appender();
    if (appender == null) return false;
    Path parent = file.getParent();
    if (parent != null) Files.createDirectories(parent);
    appender.setStream(new TeeStream(new FileOutputStream(file.toFile()), console));
    return true;
  }

  /**
   * Keeps the Jetty logs on the given console, all of them, with warnings and errors colored as
   * when they are copied from the file (used when there is no log file); returns whether it could
   * be done (see {@link #redirectTo(Path, PrintStream)}).
   */
  static boolean colorOn(PrintStream console) {
    StdErrAppender appender = appender();
    if (appender == null) return false;
    appender.setStream(new ConsoleStream(console));
    return true;
  }

  /** The appender shared by all Jetty loggers, or {@code null} if Jetty does not use jetty-slf4j-impl. */
  private static StdErrAppender appender() {
    ILoggerFactory factory;
    try {
      factory = LoggerFactory.getILoggerFactory();
    } catch (LinkageError ex) {
      return null;
    }
    if (!(factory instanceof JettyLoggerFactory jetty)) return null;
    // All Jetty loggers share the appender of the root logger
    return jetty.getJettyLogger(Logger.ROOT_LOGGER_NAME).getAppender() instanceof StdErrAppender appender
        ? appender : null;
  }

  /**
   * The location of jetty-slf4j-impl, as a {@code file:} URI, or {@code null} if unknown.
   *
   * <p>Jetty hides its classes from the web application, but not the resources of its jars: the
   * web application's own SLF4J would find the jetty-slf4j-impl provider in
   * {@code META-INF/services} and report that it cannot load it. Adding this location to the
   * server classes of the web application hides the whole jar.
   */
  static String implementationLocation() {
    try {
      var source = JettyLoggerFactory.class.getProtectionDomain().getCodeSource();
      return source == null || source.getLocation() == null ? null : source.getLocation().toURI().toString();
    } catch (Exception | LinkageError ex) {
      return null;
    }
  }

  /** Whether a log entry is a warning or an error. */
  static boolean isWarningOrError(String entry) {
    String level = level(entry);
    return level != null && (level.startsWith("WARN") || level.equals("ERROR"));
  }

  /** The level in the header of a log entry, or {@code null} if it has none. */
  private static String level(String entry) {
    Matcher matcher = LEVEL.matcher(entry);
    return matcher.find() ? matcher.group(1) : null;
  }

  /**
   * The entry as printed on the console: warnings in {@link Console#warning(String) yellow},
   * errors in {@link Console#error(String) red}, stack trace included, when colors are on; other
   * entries unchanged.
   */
  static String forConsole(String entry) {
    String level = level(entry);
    if ("ERROR".equals(level)) return Console.error(entry);
    if (level != null && level.startsWith("WARN")) return Console.warning(entry);
    return entry;
  }

  /**
   * Writes everything to the file and copies warnings and errors to the console, colored there
   * only, so that the file never contains escape codes.
   *
   * <p>{@link StdErrAppender} prints each entry, stack trace included, with a single
   * {@code println(Object)}; anything written otherwise only goes to the file.
   */
  static final class TeeStream extends PrintStream {

    private final PrintStream console;

    TeeStream(OutputStream file, PrintStream console) {
      // Auto-flush, so that the file can be followed while the server runs
      super(file, true, StandardCharsets.UTF_8);
      this.console = console;
    }

    @Override
    public void println(Object x) {
      println(String.valueOf(x));
    }

    @Override
    public void println(String x) {
      super.println(x);
      if (x != null && isWarningOrError(x)) console.println(forConsole(x));
    }

  }

  /**
   * Prints every entry on the console, warnings and errors colored (see {@link #forConsole(String)}).
   *
   * <p>As for {@link TeeStream}, only {@code println(Object)} and {@code println(String)} are
   * styled; anything written otherwise goes to the console unchanged.
   */
  static final class ConsoleStream extends PrintStream {

    private final PrintStream console;

    ConsoleStream(PrintStream console) {
      super(console, true, StandardCharsets.UTF_8);
      this.console = console;
    }

    @Override
    public void println(Object x) {
      println(String.valueOf(x));
    }

    @Override
    public void println(String x) {
      console.println(x == null ? null : forConsole(x));
    }

  }

}
