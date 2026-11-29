package org.pageseeder.berlioz.dev.gradle;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.gradle.api.GradleException;

/**
 * The optional Jetty modules the dev server can enable, named as in Jetty's {@code start.jar --add-modules}
 * so that {@code berliozDev.jettyModules} reads like the Dockerfile.
 *
 * <p>Some modules need a jar, added to the {@code berliozDevServer} configuration with the launcher's Jetty
 * version; the others are set up by the launcher ({@code --module=name}).
 */
enum JettyModule {

  /** Servlet annotations and {@code ServletContainerInitializer}s: enabled by Jetty when its jar is present. */
  EE8_ANNOTATIONS("ee8-annotations", "org.eclipse.jetty.ee8:jetty-ee8-annotations",
      "@WebServlet, @WebFilter and @WebListener"),

  /** {@code Forwarded} and {@code X-Forwarded-*} headers. */
  FORWARDED("forwarded", null,
      "Forwarded/X-Forwarded-* headers set the request scheme, host and client address"),

  /** Request log, written to {@code build/berlioz-dev/request.log}. */
  REQUESTLOG("requestlog", null, "request log"),

  /** Sessions saved in files, kept across restarts. */
  SESSION_STORE_FILE("session-store-file", null, "sessions kept across restarts, their attributes must be serializable");

  /** Modules always enabled locally (or their dependencies), accepted in {@code jettyModules} for convenience. */
  static final Set<String> BASELINE = Set.of("server", "http", "deploy", "ee8-deploy", "ee8-webapp",
      "ee8-servlet", "ee8-security", "ee-webapp", "sessions");

  /** Modules for HTTPS, enabled locally by {@code berliozDev.httpsEnabled}. */
  static final Set<String> HTTPS = Set.of("ssl", "https");

  /** Modules with no effect on the web application, not applicable to a local server. */
  static final Set<String> NOT_APPLICABLE = Set.of("console-capture");

  private final String moduleName;

  private final String artifact;

  private final String description;

  JettyModule(String moduleName, String artifact, String description) {
    this.moduleName = moduleName;
    this.artifact = artifact;
    this.description = description;
  }

  /** The Jetty module name, e.g. {@code ee8-annotations}. */
  String moduleName() {
    return this.moduleName;
  }

  /** The {@code group:name} of the jar this module needs, if any. */
  Optional<String> artifact() {
    return Optional.ofNullable(this.artifact);
  }

  String description() {
    return this.description;
  }

  /** The module with this name, including Jetty's deprecated {@code http-forwarded}. */
  static Optional<JettyModule> forName(String name) {
    String normalized = "http-forwarded".equals(name) ? "forwarded" : name;
    return Arrays.stream(values()).filter(m -> m.moduleName.equals(normalized)).findFirst();
  }

  /**
   * The optional modules named, ignoring those always enabled locally.
   *
   * @throws GradleException for an unknown or unsupported module
   */
  static Set<JettyModule> resolve(Collection<String> names) {
    Set<JettyModule> modules = EnumSet.noneOf(JettyModule.class);
    for (String raw : names) {
      String name = raw.trim();
      if (name.isEmpty() || BASELINE.contains(name) || NOT_APPLICABLE.contains(name)) continue;
      if (HTTPS.contains(name)) {
        throw new GradleException("Jetty module '" + name + "' in berliozDev.jettyModules: HTTPS is set with"
            + " berliozDev.httpsEnabled");
      }
      modules.add(forName(name).orElseThrow(() -> new GradleException("Unsupported Jetty module '" + name
          + "' in berliozDev.jettyModules, expected one of: " + supportedNames())));
    }
    return modules;
  }

  static String supportedNames() {
    return Arrays.stream(values()).map(JettyModule::moduleName).collect(Collectors.joining(", "));
  }

  /** The module names, in the order of this enum. */
  static List<String> names(Collection<JettyModule> modules) {
    return modules.stream().sorted().map(JettyModule::moduleName).toList();
  }

}
