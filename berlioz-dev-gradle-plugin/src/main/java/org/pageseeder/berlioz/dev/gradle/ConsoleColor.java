package org.pageseeder.berlioz.dev.gradle;

import java.util.List;
import java.util.Locale;

import javax.inject.Inject;

import org.gradle.StartParameter;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Optional;

/**
 * Whether the dev server colors its console output: {@code always} or {@code never}, resolved
 * from {@link BerliozDevExtension#getColor() berliozDev.color}.
 *
 * <p>The forked server JVM only sees pipes to Gradle, so the decision is made here. The Gradle
 * console mode is read when the arguments are computed, from the {@link StartParameter} of the
 * running build: when the configuration cache is reused, a value read while configuring would be
 * the one of the build that stored the entry, whatever {@code --console} says now.
 * {@code NO_COLOR} and {@code TERM} are read through providers, so they are configuration cache
 * inputs.
 */
public abstract class ConsoleColor {

  /** The setting value for colored output. */
  static final String ALWAYS = "always";

  /** The setting value for plain output. */
  static final String NEVER = "never";

  /** Lavender, the 256-color code Berlioz uses for names and values in its startup report. */
  private static final String CODE = "\u001B[38;5;147m";

  private static final String RESET = "\u001B[0m";

  /** The values of {@link BerliozDevExtension#getColor()}. */
  static final List<String> VALUES = List.of("auto", ALWAYS, NEVER);

  /**
   * Creates the setting; Gradle instantiates it and the plugin sets its values.
   *
   * <p>Public, not protected: Gradle's instantiator only uses public constructors.
   */
  @SuppressWarnings("java:S5993")
  public ConsoleColor() {
  }

  /** {@return the setting: {@code auto}, {@code always} or {@code never} (case-insensitive)} */
  @Input
  public abstract Property<String> getSetting();

  /** {@return the {@code NO_COLOR} environment variable} */
  @Input
  @Optional
  public abstract Property<String> getNoColor();

  /** {@return the {@code TERM} environment variable} */
  @Input
  @Optional
  public abstract Property<String> getTerm();

  /** {@return the parameters of the running build, for its console mode} */
  @Inject
  protected abstract StartParameter getStartParameter();

  /** {@return {@code always} or {@code never}} */
  public String resolve() {
    return resolve(getSetting().get(), getNoColor().getOrNull(), getTerm().getOrNull(),
        getStartParameter().getConsoleOutput().name());
  }

  /**
   * Styles a name or value, such as an environment variable name, as Berlioz does in its startup
   * report; paths are left plain, to keep long lines readable.
   *
   * @param text    the name or value
   * @param colored whether colors are on ({@link #resolve()} is {@code always})
   * @return the text, in lavender if colored
   */
  static String code(String text, boolean colored) {
    return colored ? CODE + text + RESET : text;
  }

  /**
   * Resolves the setting: {@code always} and {@code never} as is; {@code auto} is {@code never}
   * when {@code NO_COLOR} is set and not empty, when {@code TERM} is {@code dumb} or when the
   * Gradle console is plain, otherwise {@code always}.
   *
   * @param console the name of the Gradle console mode (compared by name, as {@code Colored}
   *                does not exist in every supported Gradle version)
   */
  static String resolve(String setting, String noColor, String term, String console) {
    String value = setting == null ? "" : setting.trim().toLowerCase(Locale.ROOT);
    if (!VALUES.contains(value)) {
      throw new InvalidUserDataException("Unsupported value '" + setting + "' for berliozDev.color: expected "
          + String.join(", ", VALUES));
    }
    if (!value.equals("auto")) return value;
    if (noColor != null && !noColor.isEmpty()) return NEVER;
    if ("dumb".equals(term)) return NEVER;
    // Rich, Verbose and Colored, and Auto: whether the client has a terminal is unknown to the daemon
    if ("Plain".equals(console)) return NEVER;
    return ALWAYS;
  }

}
