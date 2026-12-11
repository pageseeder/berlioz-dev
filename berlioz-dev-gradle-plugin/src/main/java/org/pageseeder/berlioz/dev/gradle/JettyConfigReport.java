package org.pageseeder.berlioz.dev.gradle;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The local Jetty configuration of {@code appRun} expressed as {@code start.jar} options, and its
 * differences with the Jetty configuration of a Dockerfile.
 */
final class JettyConfigReport {

  /** How much a finding matters. */
  enum Kind {
    /** Same locally and in the Dockerfile. */
    SAME("="),
    /** May change the behaviour of the web application. */
    DIFFERENT("!"),
    /** A known difference without effect on the web application (logging, HTTPS terminated by a proxy...). */
    NOTE("-");

    final String symbol;

    Kind(String symbol) {
      this.symbol = symbol;
    }
  }

  record Finding(Kind kind, String subject, String message) {
  }

  /**
   * The Jetty configuration of {@code appRun}.
   *
   * @param webInfScanJarPattern {@code berliozDev.webInfIncludeJarPattern}, or {@code null}
   * @param persistentSessions {@code berliozDev.persistentSessions}: sessions saved in files, a local
   *                           convenience not listed as a module
   */
  record Local(String jettyVersion, Set<JettyModule> modules, boolean https, String webInfScanJarPattern,
               boolean persistentSessions) {

    /** The modules, as they would be listed in {@code --add-modules}. */
    List<String> moduleNames() {
      List<String> names = new ArrayList<>(List.of("server", "http"));
      if (this.https) names.addAll(List.of("ssl", "https"));
      names.addAll(List.of("ee8-deploy", "ee8-webapp"));
      names.addAll(JettyModule.names(this.modules));
      return names;
    }

    /** The {@code jetty.*} properties that the local server sets. */
    List<String> properties() {
      List<String> properties = new ArrayList<>(List.of("jetty.httpConfig.sendServerVersion=false"));
      if (this.webInfScanJarPattern != null) properties.add(WEBINF_PATTERN + "=" + this.webInfScanJarPattern);
      return properties;
    }
  }

  private static final String WEBINF_PATTERN = "jetty.deploy.webInfScanJarPattern";

  private static final String SEND_SERVER_VERSION = "jetty.httpConfig.sendServerVersion";

  /** Prefixes of the properties of logging modules, whose differences do not affect the web application. */
  private static final List<String> LOGGING_PROPERTIES = List.of("jetty.console-capture.", "jetty.requestlog.",
      "jetty.logging.");

  private JettyConfigReport() {
  }

  /** The local configuration, as {@code start.jar} options. */
  static List<String> describe(Local local) {
    List<String> lines = new ArrayList<>();
    lines.add("Jetty " + local.jettyVersion());
    lines.add("--add-modules=" + String.join(",", local.moduleNames()));
    lines.addAll(local.properties());
    return lines;
  }

  static List<Finding> compare(Local local, DockerfileJetty docker) {
    List<Finding> findings = new ArrayList<>();
    compareVersion(local, docker, findings);
    if (docker.hasStartCommand()) {
      compareModules(local, docker, findings);
      compareProperties(local, docker, findings);
    } else {
      findings.add(new Finding(Kind.NOTE, "start.jar", "no start.jar command found: modules and properties are"
          + " not compared (the image uses its default modules)"));
    }
    return findings;
  }

  private static void compareVersion(Local local, DockerfileJetty docker, List<Finding> findings) {
    if (docker.jettyVersion() == null) {
      findings.add(new Finding(Kind.NOTE, "Jetty version", "no FROM jetty:<version> image found"));
    } else if (docker.jettyVersion().equals(local.jettyVersion())) {
      findings.add(new Finding(Kind.SAME, "Jetty " + local.jettyVersion(), ""));
    } else if ((local.jettyVersion() + ".").startsWith(docker.jettyVersion() + ".")) {
      findings.add(new Finding(Kind.NOTE, "Jetty version", "local " + local.jettyVersion() + ", Dockerfile "
          + docker.jettyVersion() + " (a floating tag, the latest " + docker.jettyVersion()
          + ".x when the image is built): pin it to compare"));
    } else {
      findings.add(new Finding(Kind.DIFFERENT, "Jetty version", "local " + local.jettyVersion() + ", Dockerfile "
          + docker.jettyVersion() + ": set berliozDev.jettyVersion = \"" + docker.jettyVersion() + "\""));
    }
  }

  private static void compareModules(Local local, DockerfileJetty docker, List<Finding> findings) {
    Set<JettyModule> dockerModules = new LinkedHashSet<>();
    Set<String> dockerHttps = new LinkedHashSet<>();
    List<String> notApplicable = new ArrayList<>();
    for (String name : docker.modules()) {
      if (JettyModule.BASELINE.contains(name)) continue;
      if (JettyModule.HTTPS.contains(name)) {
        dockerHttps.add(name);
      } else if (JettyModule.NOT_APPLICABLE.contains(name)) {
        notApplicable.add(name);
      } else if (name.equals("http-forwarded")) {
        dockerModules.add(JettyModule.FORWARDED);
        findings.add(new Finding(Kind.NOTE, name, "deprecated name of the forwarded module"));
      } else {
        JettyModule module = JettyModule.forName(name).orElse(null);
        if (module == null) {
          findings.add(new Finding(Kind.DIFFERENT, name, "Dockerfile only, not supported by berlioz-dev"));
        } else {
          dockerModules.add(module);
        }
      }
    }
    for (JettyModule module : JettyModule.values()) {
      boolean inDocker = dockerModules.contains(module);
      boolean inLocal = local.modules().contains(module);
      if (module == JettyModule.SESSION_STORE_FILE && local.persistentSessions() && !inLocal) {
        // Sessions are saved in files either way, only for convenience locally
        findings.add(inDocker
            ? new Finding(Kind.SAME, module.moduleName(), "berliozDev.persistentSessions")
            : new Finding(Kind.NOTE, module.moduleName(), "local only (berliozDev.persistentSessions),"
                + " sessions kept across restarts for convenience"));
      } else if (inDocker && inLocal) {
        findings.add(new Finding(Kind.SAME, module.moduleName(), ""));
      } else if (inDocker || inLocal) {
        // The request log has no effect on the web application
        Kind kind = module == JettyModule.REQUESTLOG ? Kind.NOTE : Kind.DIFFERENT;
        String message = (inDocker
            ? "Dockerfile only, add it to berliozDev.jettyModules"
            : "local only, add it to the Dockerfile or remove it from berliozDev.jettyModules")
            + " [" + module.description() + "]";
        findings.add(new Finding(kind, module.moduleName(), message));
      }
    }
    if (local.https() && dockerHttps.isEmpty()) {
      findings.add(new Finding(Kind.NOTE, "ssl, https", "local only (berliozDev.httpsEnabled); in production,"
          + " HTTPS is usually handled by a proxy, see the forwarded module"));
    } else if (!local.https() && !dockerHttps.isEmpty()) {
      findings.add(new Finding(Kind.DIFFERENT, String.join(", ", dockerHttps),
          "Dockerfile only: set berliozDev.httpsEnabled = true"));
    }
    if (!notApplicable.isEmpty()) {
      findings.add(new Finding(Kind.NOTE, String.join(", ", notApplicable), "not applicable locally"));
    }
  }

  private static void compareProperties(Local local, DockerfileJetty docker, List<Finding> findings) {
    Map<String, String> properties = docker.properties();
    compareProperty(WEBINF_PATTERN, local.webInfScanJarPattern(), properties.get(WEBINF_PATTERN),
        "berliozDev.webInfIncludeJarPattern", findings);
    String sendServerVersion = properties.get(SEND_SERVER_VERSION);
    if (sendServerVersion == null) {
      findings.add(new Finding(Kind.NOTE, SEND_SERVER_VERSION, "false locally, Jetty's default (true) in the"
          + " Dockerfile: the Server response header is only sent in production"));
    } else {
      compareProperty(SEND_SERVER_VERSION, "false", sendServerVersion, null, findings);
    }
    List<String> logging = new ArrayList<>();
    for (Map.Entry<String, String> property : properties.entrySet()) {
      String name = property.getKey();
      if (name.equals(WEBINF_PATTERN) || name.equals(SEND_SERVER_VERSION)) continue;
      if (LOGGING_PROPERTIES.stream().anyMatch(name::startsWith)) {
        logging.add(name);
      } else {
        findings.add(new Finding(Kind.DIFFERENT, name, "Dockerfile only (" + property.getValue()
            + "), Jetty's default locally"));
      }
    }
    if (!logging.isEmpty()) {
      findings.add(new Finding(Kind.NOTE, String.join(", ", logging), "logging only, not compared"));
    }
  }

  private static void compareProperty(String name, String local, String docker, String setting,
                                      List<Finding> findings) {
    if (Objects.equals(local, docker)) {
      if (local != null) findings.add(new Finding(Kind.SAME, name, ""));
      return;
    }
    String fix = setting == null ? "" : docker == null ? ": clear " + setting : ": set " + setting;
    findings.add(new Finding(Kind.DIFFERENT, name, "local " + display(local) + ", Dockerfile " + display(docker)
        + fix));
  }

  private static String display(String value) {
    return value == null ? "unset (Jetty's default)" : value;
  }

  /** The report printed by the jettyConfig task. */
  static String format(Local local, String dockerfileName, DockerfileJetty docker) {
    StringBuilder out = new StringBuilder("Local Jetty configuration (appRun), as start.jar options:\n");
    for (String line : describe(local)) out.append("  ").append(line).append('\n');
    if (docker == null) return out.toString();
    out.append('\n').append("Compared with ").append(dockerfileName).append(":\n");
    List<Finding> findings = compare(local, docker);
    for (Finding finding : findings) {
      out.append("  ").append(finding.kind().symbol).append(' ').append(finding.subject());
      if (!finding.message().isEmpty()) out.append(": ").append(finding.message());
      out.append('\n');
    }
    long differences = findings.stream().filter(f -> f.kind() == Kind.DIFFERENT).count();
    out.append('\n').append(differences == 0
        ? "No difference that may change the behaviour of the web application."
        : differences + (differences == 1 ? " difference" : " differences")
            + " (!) that may change the behaviour of the web application.").append('\n');
    return out.toString();
  }

}
