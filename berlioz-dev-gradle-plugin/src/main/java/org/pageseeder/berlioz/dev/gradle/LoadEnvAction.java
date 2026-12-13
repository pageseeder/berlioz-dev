package org.pageseeder.berlioz.dev.gradle;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.gradle.api.Action;
import org.gradle.api.Task;
import org.gradle.api.file.RegularFile;
import org.gradle.api.logging.Logger;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.JavaExec;

/**
 * Loads the variables of a {@code .env} file into the environment of the server process and
 * warns about required variables that are not set.
 *
 * <p>Variables already set in the environment take precedence over the file, and blank values
 * in the file are ignored. Values are never logged; names are shown in lavender when the console
 * is colored, as Berlioz shows names and values in its startup report.
 *
 * <p>A class rather than a lambda, so that the task can be stored in the configuration cache;
 * the file is read when the task runs, so changes apply on the next start.
 */
final class LoadEnvAction implements Action<Task> {

  private final Provider<RegularFile> envFile;

  private final Provider<List<String>> required;

  private final ConsoleColor color;

  LoadEnvAction(Provider<RegularFile> envFile, Provider<List<String>> required, ConsoleColor color) {
    this.envFile = envFile;
    this.required = required;
    this.color = color;
  }

  @Override
  public void execute(Task task) {
    JavaExec exec = (JavaExec) task;
    Logger logger = task.getLogger();
    File file = this.envFile.isPresent() ? this.envFile.get().getAsFile() : null;
    boolean colored = ConsoleColor.ALWAYS.equals(this.color.resolve());
    if (file != null && file.isFile()) {
      load(exec, file, logger, colored);
    } else if (file != null) {
      logger.info("Environment file {} not found", file);
    }
    warnMissing(exec, file, logger, colored);
  }

  /** Sets the variables of the file that are not already set in the environment. */
  private static void load(JavaExec exec, File file, Logger logger, boolean colored) {
    Map<String, String> values;
    try {
      values = DotEnv.parse(Files.readString(file.toPath(), StandardCharsets.UTF_8), file.getName());
    } catch (IOException ex) {
      throw new UncheckedIOException("Unable to read " + file, ex);
    }
    List<String> loaded = new ArrayList<>();
    List<String> overridden = new ArrayList<>();
    for (Map.Entry<String, String> entry : values.entrySet()) {
      if (entry.getValue().isBlank()) continue;
      if (isSet(exec.getEnvironment().get(entry.getKey()))) {
        overridden.add(entry.getKey());
      } else {
        exec.environment(entry.getKey(), entry.getValue());
        loaded.add(entry.getKey());
      }
    }
    logger.lifecycle("Loaded {} environment variable(s) from {}{}", loaded.size(), file,
        loaded.isEmpty() ? "" : ": " + names(loaded, colored));
    if (!overridden.isEmpty()) {
      logger.lifecycle("Kept from the current environment: {}", names(overridden, colored));
    }
  }

  /** The names separated by commas, each in lavender if colored. */
  static String names(List<String> names, boolean colored) {
    StringBuilder out = new StringBuilder();
    for (String name : names) {
      if (out.length() > 0) out.append(", ");
      out.append(ConsoleColor.code(name, colored));
    }
    return out.toString();
  }

  /** Warns about the required variables that are not set. */
  private void warnMissing(JavaExec exec, File file, Logger logger, boolean colored) {
    List<String> missing = new ArrayList<>();
    for (String name : this.required.get()) {
      if (!isSet(exec.getEnvironment().get(name))) missing.add(name);
    }
    if (!missing.isEmpty() && logger.isWarnEnabled()) {
      String warning = "[WARNING] Missing environment variable(s): " + names(missing, colored) + "\n" + hint(file);
      logger.warn("\n{}\n", ConsoleColor.warning(warning, colored));
    }
  }

  /** Where to set the missing variables. */
  private static String hint(File file) {
    if (file == null) {
      return "Set them in the environment, or use berliozDev { env = ... } to load a .env file.";
    }
    String notFound = file.isFile() ? "" : " (not found)";
    return "Set them in " + file + notFound + " or in the environment.";
  }

  private static boolean isSet(Object value) {
    return value != null && !value.toString().isBlank();
  }

}
