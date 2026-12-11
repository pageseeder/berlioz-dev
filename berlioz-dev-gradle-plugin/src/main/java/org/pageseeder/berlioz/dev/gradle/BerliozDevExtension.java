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
   * Host name of the server URLs, e.g. {@code developer.localhost} (default: {@code localhost}):
   * used in the URLs printed at startup and in the self-signed certificate, which is created
   * again when it does not cover this name. The server still listens on all interfaces; browsers
   * resolve {@code *.localhost} to the loopback address, other names need a hosts file entry.
   */
  public abstract Property<String> getHostname();

  /** HTTP port (default: 8080). */
  public abstract Property<Integer> getHttpPort();

  /** Whether to also listen on HTTPS with a self-signed certificate (default: true). */
  public abstract Property<Boolean> getHttpsEnabled();

  /** HTTPS port (default: 8443). */
  public abstract Property<Integer> getHttpsPort();

  /** JDWP port used by {@code appRunDebug} (default: 5005). */
  public abstract Property<Integer> getDebugPort();

  /** Context path of the web application (default: {@code /}). */
  public abstract Property<String> getContextPath();

  /** Berlioz mode, passed as {@code -Dberlioz.mode} (default: none, Berlioz uses its own default). */
  public abstract Property<String> getMode();

  /** Berlioz application data directory, passed as {@code -Dberlioz.appdata} (default: none). */
  public abstract DirectoryProperty getAppdata();

  /** Web application source directory (default: {@code src/main/webapp}). */
  public abstract DirectoryProperty getWebappDirectory();

  /**
   * Tokens replaced in the {@link #getFilteredFiles() filtered files}: {@code @NAME@} is replaced
   * by the value, both in the WAR and in the web application run by {@code appRun}
   * (default: {@code APP_VERSION} = project version, {@code APP_DATE} = today in ISO format).
   */
  public abstract MapProperty<String, String> getTokens();

  /**
   * Ant-style patterns of the web application files in which tokens are replaced, relative to
   * the web application directory (default: {@code WEB-INF/config/config.xml}).
   *
   * <p>When tokens are replaced, {@code appRun} serves a copy of the web application in
   * {@code build/berlioz-dev/webapp} kept in sync with the source directory while it runs.
   */
  public abstract ListProperty<String> getFilteredFiles();

  /**
   * Pattern of the jars scanned for {@code web-fragment.xml} and {@code META-INF/resources},
   * set as the {@code org.eclipse.jetty.server.webapp.WebInfIncludeJarPattern} context attribute
   * (default: none, Jetty's own default).
   */
  public abstract Property<String> getWebInfIncludeJarPattern();

  /**
   * PKCS12 keystore for HTTPS; created with a self-signed certificate for {@link #getHostname()
   * the host name} and localhost if it does not exist (default: {@code build/berlioz-dev/keystore.p12}). Keep it outside the build
   * directory to avoid accepting a new certificate after each clean.
   */
  public abstract RegularFileProperty getKeystore();

  /**
   * A {@code .env} file whose variables are set in the environment of the server process
   * (default: none). Variables already set in the environment take precedence; blank values are
   * ignored. Read each time the server starts.
   */
  public abstract RegularFileProperty getEnv();

  /** Environment variables to warn about when the server starts without them (default: none). */
  public abstract ListProperty<String> getRequiredEnv();

  /** Additional JVM arguments for the server. */
  public abstract ListProperty<String> getJvmArgs();

  /**
   * File the Jetty server logs are written to, emptied each time the server starts, so that they
   * are not mixed with the output of the web application; Jetty's warnings and errors are still
   * printed on the console (default:
   * {@code build/berlioz-dev/jetty.log}). To log to the console instead, clear the convention: {@code jettyLog.convention(null as RegularFile?)}.
   * Logs of the web application itself (its own SLF4J binding, e.g. Logback) are not affected.
   */
  public abstract RegularFileProperty getJettyLog();

  /** Overrides the Jetty version of the launcher (default: none, the launcher's own version). */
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
   */
  public abstract Property<Boolean> getPersistentSessions();

  /**
   * The Dockerfile the {@code jettyConfig} task compares the local Jetty configuration with: its
   * {@code start.jar} options ({@code --add-modules} and {@code jetty.*} properties) and the version
   * of its {@code jetty} base image (default: {@code Dockerfile} in the project directory).
   */
  public abstract RegularFileProperty getDockerfile();

}
