package org.pageseeder.berlioz.dev.gradle;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * JVM arguments of the dev server: Berlioz system properties and additional arguments.
 *
 * <p>{@code -Dberlioz.color} and {@code -Dberlioz.console} come before the additional arguments, so
 * that they can override them.
 */
public abstract class DevServerJvmArguments implements CommandLineArgumentProvider {

  /** The values of {@link BerliozDevExtension#getConsole()}. */
  static final List<String> CONSOLE_LEVELS = List.of("quiet", "normal", "verbose", "legacy");

  /**
   * Creates the arguments; Gradle instantiates them and the plugin sets their values.
   *
   * <p>Public, not protected: Gradle's instantiator only uses public constructors.
   */
  @SuppressWarnings("java:S5993")
  public DevServerJvmArguments() {
  }

  /** {@return the Berlioz mode, passed as {@code -Dberlioz.mode} (unset for Berlioz's default)} */
  @Input
  @Optional
  public abstract Property<String> getMode();

  /** {@return the Berlioz application data directory, passed as {@code -Dberlioz.appdata} (optional)} */
  @Internal
  public abstract DirectoryProperty getAppdata();

  /** {@return whether to color the console, passed as {@code -Dberlioz.color} for Berlioz and the app's logging} */
  @Nested
  public abstract Property<ConsoleColor> getColor();

  /** {@return how much Berlioz reports at startup and shutdown, passed as {@code -Dberlioz.console}} */
  @Input
  public abstract Property<String> getConsole();

  /** {@return the additional JVM arguments} */
  @Input
  public abstract ListProperty<String> getJvmArgs();

  /**
   * {@return the Berlioz system properties, then the additional JVM arguments}
   */
  @Override
  public Iterable<String> asArguments() {
    List<String> args = new ArrayList<>();
    if (getMode().isPresent()) {
      args.add("-Dberlioz.mode=" + getMode().get());
    }
    if (getAppdata().isPresent()) {
      args.add("-Dberlioz.appdata=" + getAppdata().get().getAsFile().getAbsolutePath());
    }
    args.add("-Dberlioz.color=" + getColor().get().resolve());
    args.add("-Dberlioz.console=" + consoleLevel(getConsole().get()));
    args.addAll(getJvmArgs().get());
    return args;
  }

  /**
   * {@return the level in lower case, as Berlioz expects it}
   *
   * @throws InvalidUserDataException if it is not one of {@link #CONSOLE_LEVELS} (case-insensitive):
   *         Berlioz would only warn and use {@code normal}
   */
  static String consoleLevel(String value) {
    String level = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    if (!CONSOLE_LEVELS.contains(level)) {
      throw new InvalidUserDataException("Unsupported value '" + value + "' for berliozDev.console: expected "
          + String.join(", ", CONSOLE_LEVELS));
    }
    return level;
  }

}
