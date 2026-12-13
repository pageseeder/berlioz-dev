package org.pageseeder.berlioz.dev.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;

class JettyConfigReportTest {

  private static final String DOCKERFILE = String.join("\n",
      "FROM jetty:12.0.41-jre21",
      "RUN java -jar \"$JETTY_HOME/start.jar\" --create-start-ini \\",
      " --add-modules=server,console-capture,ee8-deploy,http,forwarded,requestlog,ee8-annotations,gzip,ee8-webapp \\",
      " jetty.httpConfig.sendServerVersion=false \\",
      " \"jetty.deploy.webInfScanJarPattern=.*/pso-[^/]*\\.jar\\$\" \\",
      " jetty.requestlog.timezone=GMT \\",
      " jetty.httpConfig.requestHeaderSize=16384",
      "");

  @Test
  void describesLocalConfigurationAsStartOptions() {
    JettyConfigReport.Local local = new JettyConfigReport.Local("12.0.41",
        EnumSet.of(JettyModule.SESSION_STORE_FILE, JettyModule.EE8_ANNOTATIONS), true, ".*/pso-[^/]*\\.jar$",
        false);
    assertEquals(List.of(
        "Jetty 12.0.41",
        "--add-modules=server,http,ssl,https,ee8-deploy,ee8-webapp,ee8-annotations,session-store-file",
        "jetty.httpConfig.sendServerVersion=false",
        "jetty.deploy.webInfScanJarPattern=.*/pso-[^/]*\\.jar$"), JettyConfigReport.describe(local));
  }

  @Test
  void reportsDifferences() {
    JettyConfigReport.Local local = new JettyConfigReport.Local("12.0.40",
        EnumSet.of(JettyModule.FORWARDED, JettyModule.SESSION_STORE_FILE), true, null, false);
    List<JettyConfigReport.Finding> findings = JettyConfigReport.compare(local, DockerfileJetty.parse(DOCKERFILE));

    assertFinding(findings, JettyConfigReport.Kind.DIFFERENT, "Jetty version", "berliozDev.jettyVersion = \"12.0.41\"");
    assertFinding(findings, JettyConfigReport.Kind.SAME, "forwarded", "");
    assertFinding(findings, JettyConfigReport.Kind.DIFFERENT, "ee8-annotations", "add it to berliozDev.jettyModules");
    assertFinding(findings, JettyConfigReport.Kind.DIFFERENT, "session-store-file", "remove it from");
    assertFinding(findings, JettyConfigReport.Kind.NOTE, "requestlog", "Dockerfile only");
    assertFinding(findings, JettyConfigReport.Kind.DIFFERENT, "gzip", "not supported by berlioz-dev");
    assertFinding(findings, JettyConfigReport.Kind.NOTE, "ssl, https", "local only");
    assertFinding(findings, JettyConfigReport.Kind.NOTE, "console-capture", "not applicable");
    assertFinding(findings, JettyConfigReport.Kind.DIFFERENT, "jetty.deploy.webInfScanJarPattern",
        "set berliozDev.webInfIncludeJarPattern");
    assertFinding(findings, JettyConfigReport.Kind.SAME, "jetty.httpConfig.sendServerVersion", "");
    assertFinding(findings, JettyConfigReport.Kind.DIFFERENT, "jetty.httpConfig.requestHeaderSize", "16384");
    assertFinding(findings, JettyConfigReport.Kind.NOTE, "jetty.requestlog.timezone", "logging only");
    // Modules always enabled locally are not reported
    assertTrue(findings.stream().noneMatch(f -> f.subject().equals("ee8-webapp")), findings::toString);

    String report = JettyConfigReport.format(local, "Dockerfile", DockerfileJetty.parse(DOCKERFILE));
    assertTrue(report.contains("6 differences (!)"), report);
  }

  @Test
  void floatingImageTagIsANote() {
    JettyConfigReport.Local local = new JettyConfigReport.Local("12.0.41", EnumSet.noneOf(JettyModule.class), false, null, false);
    List<JettyConfigReport.Finding> findings = JettyConfigReport.compare(local, DockerfileJetty.parse("FROM jetty:12-jre21\n"));
    assertFinding(findings, JettyConfigReport.Kind.NOTE, "Jetty version", "floating tag");
    findings = JettyConfigReport.compare(local, DockerfileJetty.parse("FROM jetty:12.1-jre21\n"));
    assertFinding(findings, JettyConfigReport.Kind.DIFFERENT, "Jetty version", "12.1");
  }

  @Test
  void reportsNoDifference() {
    String dockerfile = """
        FROM jetty:12.0.41
        RUN java -jar start.jar --add-modules=http,http-forwarded,ee8-webapp jetty.httpConfig.sendServerVersion=false
        """;
    JettyConfigReport.Local local = new JettyConfigReport.Local("12.0.41", EnumSet.of(JettyModule.FORWARDED), false, null, false);
    String report = JettyConfigReport.format(local, "Dockerfile", DockerfileJetty.parse(dockerfile));
    assertTrue(report.contains("= forwarded"), report);
    assertTrue(report.contains("No difference"), report);
  }

  @Test
  void persistentSessionsAreNotADifference() {
    String withoutSessions = """
        FROM jetty:12.0.41
        RUN java -jar start.jar --add-modules=http,ee8-webapp jetty.httpConfig.sendServerVersion=false
        """;
    JettyConfigReport.Local local = new JettyConfigReport.Local("12.0.41", EnumSet.noneOf(JettyModule.class), false,
        null, true);
    String report = JettyConfigReport.format(local, "Dockerfile", DockerfileJetty.parse(withoutSessions));
    assertTrue(report.contains("- session-store-file: local only (berliozDev.persistentSessions)"), report);
    assertTrue(report.contains("No difference"), report);
    // Not listed as a module, so that it is not copied to the Dockerfile
    assertTrue(report.contains("--add-modules=server,http,ee8-deploy,ee8-webapp\n"), report);

    String withSessions = withoutSessions.replace("ee8-webapp", "ee8-webapp,session-store-file");
    List<JettyConfigReport.Finding> findings = JettyConfigReport.compare(local, DockerfileJetty.parse(withSessions));
    assertFinding(findings, JettyConfigReport.Kind.SAME, "session-store-file", "berliozDev.persistentSessions");
  }

  @Test
  void resolvesModuleNames() {
    assertEquals(EnumSet.of(JettyModule.EE8_ANNOTATIONS, JettyModule.FORWARDED),
        JettyModule.resolve(List.of("server", "http-forwarded", "console-capture", "ee8-annotations", "ee8-webapp")));
    Set<String> gzip = Set.of("gzip");
    GradleException unknown = assertThrows(GradleException.class, () -> JettyModule.resolve(gzip));
    assertTrue(unknown.getMessage().contains("ee8-annotations, forwarded, requestlog, session-store-file"),
        unknown.getMessage());
    Set<String> ssl = Set.of("ssl");
    GradleException https = assertThrows(GradleException.class, () -> JettyModule.resolve(ssl));
    assertTrue(https.getMessage().contains("httpsEnabled"), https.getMessage());
  }

  private static void assertFinding(List<JettyConfigReport.Finding> findings, JettyConfigReport.Kind kind,
                                    String subject, String messagePart) {
    assertTrue(findings.stream().anyMatch(f -> f.kind() == kind && f.subject().equals(subject)
        && f.message().contains(messagePart)), () -> kind + " " + subject + " '" + messagePart + "' in " + findings);
  }

}
