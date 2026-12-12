package org.pageseeder.berlioz.dev.gradle;

import java.util.ArrayList;
import java.util.List;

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
 * <p>{@code -Dberlioz.color} comes before the additional arguments, so that they can override it.
 */
public abstract class DevServerJvmArguments implements CommandLineArgumentProvider {

  /** Creates the arguments; Gradle instantiates them and the plugin sets their values. */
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
    args.addAll(getJvmArgs().get());
    return args;
  }

}
