package org.pageseeder.berlioz.dev.gradle;

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;

/**
 * Settings of the Berlioz dev server, available as {@code berliozDev { ... }}.
 */
public abstract class BerliozDevExtension {

  /**
   * Creates the extension; Gradle instantiates it and the plugin sets its conventions.
   *
   * <p>Public, not protected: Gradle's instantiator only uses public constructors.
   */
  @SuppressWarnings("java:S5993")
  public BerliozDevExtension() {
  }

  /**
   * Host name of the server URLs, e.g. {@code developer.localhost} (default: {@code localhost}):
   * used in the URLs printed at startup and in the self-signed certificate, which is created
   * again when it does not cover this name. The server still listens on all interfaces; browsers
   * resolve {@code *.localhost} to the loopback address, other names need a hosts file entry.
   *
   * @return the host name of the server URLs
   */
  public abstract Property<String> getHostname();

  /** {@return the HTTP port (default: 8080)} */
  public abstract Property<Integer> getHttpPort();

  /** {@return whether to also listen on HTTPS with a self-signed certificate (default: true)} */
  public abstract Property<Boolean> getHttpsEnabled();

  /** {@return the HTTPS port (default: 8443)} */
  public abstract Property<Integer> getHttpsPort();

  /** {@return the JDWP port used by {@code appRunDebug} (default: 5005)} */
  public abstract Property<Integer> getDebugPort();

  /** {@return the context path of the web application (default: {@code /})} */
  public abstract Property<String> getContextPath();

  /** {@return the Berlioz mode, passed as {@code -Dberlioz.mode} (default: none, Berlioz uses its own default)} */
  public abstract Property<String> getMode();

  /** {@return the Berlioz application data directory, passed as {@code -Dberlioz.appdata} (default: none)} */
  public abstract DirectoryProperty getAppdata();

  /**
   * How much Berlioz reports on the console at startup and shutdown, passed as
   * {@code -Dberlioz.console} (default: {@code normal}), case-insensitive:
   * <ul>
   *   <li>{@code quiet}: one summary line, then every warning and error</li>
   *   <li>{@code normal}: one status line per section, warnings and errors</li>
   *   <li>{@code verbose}: also the files looked at, where each setting came from and stack traces</li>
   *   <li>{@code legacy}: the format of Berlioz 0.14.7 (deprecated, removed in Berlioz 1.0)</li>
   * </ul>
   * Read by Berlioz 0.14.8 and later, ignored by older versions. As a system property, it takes
   * precedence over the {@code BERLIOZ_CONSOLE} environment variable (e.g. in a {@code .env} file),
   * but not over a {@code berlioz.console} parameter in {@code web.xml}.
   *
   * @return the Berlioz console level
   */
  public abstract Property<String> getConsole();

  /** {@return the web application source directory (default: {@code src/main/webapp})} */
  public abstract DirectoryProperty getWebappDirectory();

  /**
   * Tokens replaced in the {@link #getFilteredFiles() filtered files}: {@code @NAME@} is replaced
   * by the value, both in the WAR and in the web application run by {@code appRun}
   * (default: {@code APP_VERSION} = project version, {@code APP_DATE} = today in ISO format).
   *
   * @return the tokens to replace, by name
   */
  public abstract MapProperty<String, String> getTokens();

  /**
   * Ant-style patterns of the web application files in which tokens are replaced, relative to
   * the web application directory (default: {@code WEB-INF/config/config.xml}).
   *
   * <p>When tokens are replaced, {@code appRun} serves a copy of the web application in
   * {@code build/berlioz-dev/webapp} kept in sync with the source directory while it runs.
   *
   * @return the patterns of the files in which tokens are replaced
   */
  public abstract ListProperty<String> getFilteredFiles();

  /**
   * Pattern of the jars scanned for {@code web-fragment.xml} and {@code META-INF/resources},
   * set as the {@code org.eclipse.jetty.server.webapp.WebInfIncludeJarPattern} context attribute
   * (default: none, Jetty's own default).
   *
   * @return the pattern of the jars to scan
   */
  public abstract Property<String> getWebInfIncludeJarPattern();

  /**
   * PKCS12 keystore for HTTPS; created with a self-signed certificate for {@link #getHostname()
   * the host name} and localhost if it does not exist (default: {@code build/berlioz-dev/keystore.p12}). Keep it outside the build
   * directory to avoid accepting a new certificate after each clean.
   *
   * @return the keystore file
   */
  public abstract RegularFileProperty getKeystore();

  /**
   * A {@code .env} file whose variables are set in the environment of the server process
   * (default: none). Variables already set in the environment take precedence; blank values are
   * ignored. Read each time the server starts.
   *
   * @return the {@code .env} file
   */
  public abstract RegularFileProperty getEnv();

  /** {@return the environment variables to warn about when the server starts without them (default: none)} */
  public abstract ListProperty<String> getRequiredEnv();

  /** {@return the additional JVM arguments for the server} */
  public abstract ListProperty<String> getJvmArgs();

  /**
   * File the Jetty server logs are written to, emptied each time the server starts, so that they
   * are not mixed with the output of the web application; Jetty's warnings and errors are still
   * printed on the console (default:
   * {@code build/berlioz-dev/jetty.log}). To log to the console instead, clear the convention: {@code jettyLog.convention(null as RegularFile?)}.
   * Logs of the web application itself (its own SLF4J binding, e.g. Logback) are not affected.
   *
   * @return the Jetty log file
   */
  public abstract RegularFileProperty getJettyLog();

  /** {@return the Jetty version overriding the launcher's (default: none, the launcher's own version)} */
  public abstract Property<String> getJettyVersion();

  /**
   * Optional Jetty modules to enable, named as in {@code start.jar --add-modules} (default: none):
   * <ul>
   *   <li>{@code ee8-annotations}: servlet annotations ({@code @WebServlet}, {@code @WebFilter},
   *       {@code @WebListener}) and {@code ServletContainerInitializer}s</li>
   *   <li>{@code forwarded}: the {@code Forwarded} and {@code X-Forwarded-*} headers set the request
   *       scheme, host and client address ({@code http-forwarded} is accepted too)</li>
   *   <li>{@code requestlog}: requests are logged to {@code build/berlioz-dev/request.log}</li>
   *   <li>{@code session-store-file}: sessions are saved in {@code build/berlioz-dev/sessions} and kept
   *       across restarts</li>
   * </ul>
   * Modules always enabled locally ({@code server}, {@code http}, {@code ee8-deploy}, {@code ee8-webapp}...)
   * and {@code console-capture} are accepted and ignored, so the list of a Dockerfile can be copied as is,
   * except for {@code ssl} and {@code https} ({@link #getHttpsEnabled()}).
   * The {@code jettyConfig} task compares them with the Dockerfile.
   *
   * @return the names of the Jetty modules to enable
   */
  public abstract SetProperty<String> getJettyModules();

  /**
   * Whether to keep sessions across restarts, so that you stay logged in (default: false).
   *
   * <p>Sessions are saved in {@code build/berlioz-dev/sessions}, made private to the user where possible, and removed
   * by {@code clean}: they hold session IDs and attributes, often credentials. Their attributes must be
   * serializable: Jetty warns about those that are not and keeps the session in memory only. A session
   * that can no longer be read, typically because the class of an attribute has changed, is deleted
   * and the request gets a new one.
   *
   * <p>A local convenience, independent of production: the {@code jettyConfig} task does not report it
   * as a difference with the Dockerfile. To match a Dockerfile that saves sessions in files, add the
   * {@code session-store-file} module to {@link #getJettyModules()} instead (same effect).
   *
   * @return whether sessions are kept across restarts
   */
  public abstract Property<Boolean> getPersistentSessions();

  /**
   * Whether the run tasks color their console output: {@code auto} (default), {@code always} or
   * {@code never}, case-insensitive. The server's output is a pipe to Gradle, so the server cannot
   * tell whether a person is watching: the plugin decides and passes it on as the launcher's
   * {@code --color} option and the {@code -Dberlioz.color} system property, which Berlioz and the
   * app's logging configuration can read.
   *
   * <p>{@code auto} is {@code never} when the {@code NO_COLOR} environment variable is set and not
   * empty, when {@code TERM} is {@code dumb} or when Gradle's console is plain ({@code --console=plain}),
   * otherwise {@code always}: Gradle cannot tell whether its client is attached to a terminal, so
   * use one of these, or {@code never}, when the output goes to a file or to CI. {@code always} and
   * {@code never} override all of them.
   *
   * @return the color setting
   */
  public abstract Property<String> getColor();

  /**
   * The Dockerfile the {@code jettyConfig} task compares the local Jetty configuration with: its
   * {@code start.jar} options ({@code --add-modules} and {@code jetty.*} properties) and the version
   * of its {@code jetty} base image (default: {@code Dockerfile} in the project directory).
   *
   * @return the Dockerfile to compare with
   */
  public abstract RegularFileProperty getDockerfile();

}
