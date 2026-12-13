package org.pageseeder.berlioz.dev.gradle;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * Command line arguments of the dev server launcher.
 *
 * <p>The web application classpath is a {@code @Classpath} input so that running the server
 * builds the classes and resolves the libraries first; likewise, the WAR file is an input so that
 * the {@code war} task runs first.
 *
 * <p>Either the WAR file or the web application directory is served.
 */
public abstract class DevServerArguments implements CommandLineArgumentProvider {

  /**
   * Creates the arguments; Gradle instantiates them and the plugin sets their values.
   *
   * <p>Public, not protected: Gradle's instantiator only uses public constructors.
   */
  @SuppressWarnings("java:S5993")
  public DevServerArguments() {
  }

  /** {@return the WAR file served by Jetty (unset to serve the web application directory)} */
  @InputFile
  @Optional
  @PathSensitive(PathSensitivity.NONE)
  public abstract RegularFileProperty getWar();

  /** {@return the directory served by Jetty: the staging copy when tokens are replaced, otherwise the source} */
  @Internal
  public abstract DirectoryProperty getWebappDirectory();

  /** {@return the source directory mirrored into the web application directory (unset to serve the source in place)} */
  @Internal
  public abstract DirectoryProperty getWebappSource();

  /** {@return the tokens replaced in the filtered files, by name (not with a WAR)} */
  @Input
  public abstract MapProperty<String, String> getTokens();

  /** {@return the patterns of the files in which tokens are replaced (not with a WAR)} */
  @Input
  public abstract ListProperty<String> getFilteredFiles();

  /** {@return the web application classpath: classes and jars of {@code WEB-INF} (not with a WAR)} */
  @Classpath
  public abstract ConfigurableFileCollection getWebappClasspath();

  /** {@return the context path of the web application} */
  @Input
  public abstract Property<String> getContextPath();

  /** {@return the host name of the server URLs and of the self-signed certificate} */
  @Input
  public abstract Property<String> getHostname();

  /** {@return the HTTP port} */
  @Input
  public abstract Property<Integer> getHttpPort();

  /** {@return the HTTPS port (unset to disable HTTPS)} */
  @Input
  @Optional
  public abstract Property<Integer> getHttpsPort();

  /** {@return the PKCS12 keystore for HTTPS, created if it does not exist} */
  @Internal
  public abstract RegularFileProperty getKeystore();

  /** {@return the pattern of the jars scanned for web fragments and resources (unset for Jetty's default)} */
  @Input
  @Optional
  public abstract Property<String> getWebInfIncludeJarPattern();

  /** {@return Jetty's temporary directory, emptied at each start and stop} */
  @Internal
  public abstract DirectoryProperty getTempDirectory();

  /** {@return the directory in which the launcher lays out the jars as {@code WEB-INF/lib} (not with a WAR)} */
  @Internal
  public abstract DirectoryProperty getWebInfLib();

  /** {@return the file the Jetty logs are written to (unset for standard error)} */
  @Internal
  public abstract RegularFileProperty getJettyLog();

  /** {@return the optional Jetty modules (see {@link JettyModule})} */
  @Input
  public abstract SetProperty<String> getJettyModules();

  /** {@return the file of the {@code requestlog} module} */
  @Internal
  public abstract RegularFileProperty getRequestLog();

  /** {@return whether sessions are saved in the {@link #getSessionStore() session directory}, without the module} */
  @Input
  public abstract Property<Boolean> getPersistentSessions();

  /** {@return the directory of the saved sessions ({@code session-store-file} module or persistent sessions)} */
  @Internal
  public abstract DirectoryProperty getSessionStore();

  /** {@return whether the launcher colors its console output ({@code --color})} */
  @Nested
  public abstract Property<ConsoleColor> getColor();

  /**
   * {@return the {@code --name=value} options of the launcher}
   */
  @Override
  public Iterable<String> asArguments() {
    List<String> args = new ArrayList<>();
    if (getWar().isPresent()) {
      // Classes, libraries and replaced tokens are all in the WAR
      args.add("--war=" + getWar().get().getAsFile().getAbsolutePath());
    } else {
      args.add("--webapp=" + getWebappDirectory().get().getAsFile().getAbsolutePath());
      if (getWebappSource().isPresent()) {
        args.add("--webapp-source=" + getWebappSource().get().getAsFile().getAbsolutePath());
        getTokens().get().forEach((name, value) -> args.add("--token=" + name + "=" + value));
        getFilteredFiles().get().forEach(pattern -> args.add("--filter=" + pattern));
      }
      args.add("--classpath=" + getWebappClasspath().getAsPath());
      if (getWebInfLib().isPresent()) {
        args.add("--webinf-lib=" + getWebInfLib().get().getAsFile().getAbsolutePath());
      }
    }
    args.add("--context-path=" + getContextPath().get());
    args.add("--hostname=" + getHostname().get());
    args.add("--http-port=" + getHttpPort().get());
    if (getHttpsPort().isPresent()) {
      args.add("--https-port=" + getHttpsPort().get());
      args.add("--keystore=" + getKeystore().get().getAsFile().getAbsolutePath());
    }
    if (getWebInfIncludeJarPattern().isPresent()) {
      args.add("--webinf-include-jar-pattern=" + getWebInfIncludeJarPattern().get());
    }
    if (getTempDirectory().isPresent()) {
      File dir = getTempDirectory().get().getAsFile();
      args.add("--temp-dir=" + dir.getAbsolutePath());
    }
    if (getJettyLog().isPresent()) {
      args.add("--jetty-log=" + getJettyLog().get().getAsFile().getAbsolutePath());
    }
    for (JettyModule module : JettyModule.resolve(getJettyModules().get())) {
      args.add("--module=" + module.moduleName());
      if (module == JettyModule.REQUESTLOG) {
        args.add("--request-log=" + getRequestLog().get().getAsFile().getAbsolutePath());
      } else if (module == JettyModule.SESSION_STORE_FILE) {
        args.add("--session-store=" + getSessionStore().get().getAsFile().getAbsolutePath());
      }
    }
    if (Boolean.TRUE.equals(getPersistentSessions().get())) {
      args.add("--sessions=" + getSessionStore().get().getAsFile().getAbsolutePath());
    }
    args.add("--color=" + getColor().get().resolve());
    return args;
  }

}
