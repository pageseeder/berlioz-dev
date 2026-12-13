package org.pageseeder.berlioz.dev.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class DockerfileJettyTest {

  /** As in the Berlioz apps: --add-modules list and a double-quoted pattern. */
  @Test
  void parsesCreateStartIniWithModuleList() {
    String dockerfile = String.join("\n",
        "FROM jetty:12.0.41-jre21",
        "ENV TZ=Australia/Sydney",
        "# Configure Jetty",
        "RUN rm -rf \"$JETTY_BASE/start.d\" \\",
        " && java -jar \"$JETTY_HOME/start.jar\" \\",
        " --create-start-ini \\",
        " --add-modules=server,console-capture,ee8-deploy,http,forwarded,requestlog,session-store-file,ee8-webapp \\",
        " jetty.console-capture.timezone=$TZ \\",
        " jetty.httpConfig.sendServerVersion=false \\",
        " \"jetty.deploy.webInfScanJarPattern=.*/(pso-berlioz-kickstart|pso-bzadmin)-[^/]*\\.jar\\$\" \\",
        " jetty.requestlog.formatString=\"%{client}a - %u \\\"%r\\\" %s\"",
        "CMD [\"java\",\"-jar\",\"/usr/local/jetty/start.jar\"]",
        "");
    DockerfileJetty jetty = DockerfileJetty.parse(dockerfile);
    assertEquals("12.0.41", jetty.jettyVersion());
    assertTrue(jetty.hasStartCommand());
    assertEquals(List.of("server", "console-capture", "ee8-deploy", "http", "forwarded", "requestlog",
        "session-store-file", "ee8-webapp"), List.copyOf(jetty.modules()));
    assertEquals(Map.of(
        "jetty.console-capture.timezone", "Australia/Sydney",
        "jetty.httpConfig.sendServerVersion", "false",
        "jetty.deploy.webInfScanJarPattern", ".*/(pso-berlioz-kickstart|pso-bzadmin)-[^/]*\\.jar$",
        "jetty.requestlog.formatString", "%{client}a - %u \"%r\" %s"), jetty.properties());
  }

  /** As in stratabox-website: one --add-module per module and an unquoted pattern. */
  @Test
  void parsesRepeatedAddModuleAndUnquotedValues() {
    String dockerfile = String.join("\n",
        "ARG TIMEZONE=UTC",
        "FROM docker.io/library/jetty:12.0.30-jdk17",
        "RUN java -jar \"$JETTY_HOME/start.jar\" \\",
        " --add-module=http \\",
        " --add-module=http-forwarded \\",
        " --add-module=ee8-annotations \\",
        " jetty.deploy.webInfScanJarPattern=.*/pso-berlioz-kickstart-[^/]*\\.jar\\$ \\",
        " jetty.requestlog.timezone=\"${TIMEZONE}\"",
        "");
    DockerfileJetty jetty = DockerfileJetty.parse(dockerfile);
    assertEquals("12.0.30", jetty.jettyVersion());
    assertEquals(List.of("http", "http-forwarded", "ee8-annotations"), List.copyOf(jetty.modules()));
    // Unquoted, the shell removes the backslash before the dot
    assertEquals(".*/pso-berlioz-kickstart-[^/]*.jar$", jetty.properties().get("jetty.deploy.webInfScanJarPattern"));
    assertEquals("UTC", jetty.properties().get("jetty.requestlog.timezone"));
  }

  @Test
  void stopsAtTheNextChainedCommand() {
    DockerfileJetty jetty = DockerfileJetty.parse(
        "RUN java -jar start.jar --add-modules=http jetty.a=1 && echo jetty.b=2 --add-modules=gzip\n");
    assertEquals(List.of("http"), List.copyOf(jetty.modules()));
    assertEquals(Map.of("jetty.a", "1"), jetty.properties());
  }

  @Test
  void withoutStartCommandOrJettyImage() {
    DockerfileJetty jetty = DockerfileJetty.parse("""
        FROM jetty:12.0.41 AS build
        RUN java -jar start.jar --add-modules=forwarded
        FROM eclipse-temurin:21
        CMD ["java"]
        """);
    assertNull(jetty.jettyVersion());
    assertFalse(jetty.hasStartCommand());
    assertTrue(jetty.modules().isEmpty());
  }

  @Test
  void ignoresJettyConfigurationFromAnEarlierUnrelatedStage() {
    DockerfileJetty jetty = DockerfileJetty.parse(String.join("\n",
        "FROM jetty:12.0.30 AS build",
        "RUN java -jar start.jar --add-modules=forwarded jetty.httpConfig.sendServerVersion=false",
        "FROM jetty:12.0.41",
        "RUN java -jar start.jar --add-modules=ee8-annotations",
        ""));
    assertEquals("12.0.41", jetty.jettyVersion());
    assertTrue(jetty.hasStartCommand());
    assertEquals(List.of("ee8-annotations"), List.copyOf(jetty.modules()));
    assertTrue(jetty.properties().isEmpty());
  }

  @Test
  void inheritsJettyConfigurationFromNamedStage() {
    DockerfileJetty jetty = DockerfileJetty.parse(String.join("\n",
        "FROM jetty:12.0.41 AS configured",
        "RUN java -jar start.jar --add-modules=forwarded jetty.httpConfig.sendServerVersion=false",
        "FROM configured AS final",
        "RUN java -jar start.jar --add-modules=ee8-annotations",
        ""));
    assertEquals("12.0.41", jetty.jettyVersion());
    assertTrue(jetty.hasStartCommand());
    assertEquals(List.of("forwarded", "ee8-annotations"), List.copyOf(jetty.modules()));
    assertEquals(Map.of("jetty.httpConfig.sendServerVersion", "false"), jetty.properties());
  }

  @Test
  void keepsUnknownVariables() {
    assertEquals(List.of("a=$UNKNOWN", "b=x"), DockerfileJetty.words("a=$UNKNOWN 'b'=x", Map.of()));
    assertEquals(List.of("legacy value"), List.of(DockerfileJetty.parse(
        "ENV NAME legacy value\nRUN java -jar start.jar jetty.name=\"$NAME\"\n").properties().get("jetty.name")));
  }

}
