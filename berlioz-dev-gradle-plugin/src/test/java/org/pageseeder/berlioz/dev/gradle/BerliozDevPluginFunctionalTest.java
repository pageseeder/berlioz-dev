package org.pageseeder.berlioz.dev.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Runs the plugin in a sample build with each Gradle version listed in the {@code berliozDev.gradleVersions}
 * system property (comma-separated, {@code current} for the Gradle version running the tests).
 */
class BerliozDevPluginFunctionalTest {

  private static final String CURRENT = "current";

  @TempDir
  Path projectDir;

  static Stream<String> gradleVersions() {
    return Arrays.stream(System.getProperty("berliozDev.gradleVersions", CURRENT).split(","))
        .map(String::trim)
        .filter(v -> !v.isEmpty());
  }

  @ParameterizedTest(name = "Gradle {0}")
  @MethodSource("gradleVersions")
  void registersRunTasksAndIsConfigurationCacheCompatible(String gradleVersion) throws IOException {
    Files.createDirectories(projectDir.resolve("src/main/webapp"));
    Files.writeString(projectDir.resolve("settings.gradle.kts"), "rootProject.name = \"sample\"\n");
    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "version = \"1.2.3\"",
        "berliozDev {",
        "  hostname.set(\"sample.localhost\")",
        "  httpPort.set(8999)",
        "  httpsEnabled.set(false)",
        "  mode.set(\"local\")",
        "  appdata.set(layout.projectDirectory.dir(\"local/appdata\"))",
        "  webInfIncludeJarPattern.set(\".*/sample-[^/]*\\\\.jar$\")",
        "}",
        "tasks.register(\"printArgs\") {",
        "  val run = tasks.named<JavaExec>(\"appRun\")",
        "  val jvm = run.map { t -> t.jvmArgumentProviders.flatMap { it.asArguments() } }",
        "  val args = run.map { t -> t.argumentProviders.flatMap { it.asArguments() } }",
        "  doLast { println(\"JVM=\" + jvm.get()); println(\"ARGS=\" + args.get()) }",
        "}",
        ""));

    BuildResult tasks = run(gradleVersion, "tasks", "--group=berlioz", "--configuration-cache");
    assertTrue(tasks.getOutput().contains("appRun - "), tasks.getOutput());
    assertTrue(tasks.getOutput().contains("appRunDebug - "), tasks.getOutput());
    assertTrue(tasks.getOutput().contains("Configuration cache entry stored"), tasks.getOutput());

    String output = run(gradleVersion, "printArgs").getOutput();
    assertTrue(output.contains("-Dberlioz.mode=local"), output);
    assertTrue(output.contains("-Dberlioz.console=normal"), output);
    assertTrue(output.contains("--hostname=sample.localhost"), output);
    assertTrue(output.contains("--http-port=8999"), output);
    assertTrue(output.contains("--webinf-include-jar-pattern=.*/sample-[^/]*\\.jar$"), output);
    assertTrue(!output.contains("--https-port"), output);
    // Tokens are replaced in a staged copy of the web application
    assertTrue(output.contains("--webapp-source=" + projectDir.resolve("src/main/webapp").toRealPath()), output);
    assertTrue(output.contains("berlioz-dev/webapp,"), output);
    assertTrue(output.contains("--token=APP_VERSION=1.2.3"), output);
    assertTrue(output.contains("--filter=WEB-INF/config/config.xml"), output);
    // The jars are laid out as WEB-INF/lib outside the Jetty temp directory
    assertTrue(output.contains("--webinf-lib=" + projectDir.toRealPath().resolve("build/berlioz-dev/appRun-lib")), output);
    assertTrue(output.contains("--jetty-log=" + projectDir.toRealPath().resolve("build/berlioz-dev/jetty.log")), output);
  }

  @ParameterizedTest(name = "Gradle {0}")
  @MethodSource("gradleVersions")
  void addsJettyModules(String gradleVersion) throws IOException {
    Files.createDirectories(projectDir.resolve("src/main/webapp"));
    Files.writeString(projectDir.resolve("settings.gradle.kts"), "rootProject.name = \"sample\"\n");
    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "berliozDev {",
        "  jettyModules.addAll(\"server\", \"ee8-webapp\", \"session-store-file\", \"ee8-annotations\", \"http-forwarded\")",
        "}",
        "dependencies { add(\"berliozDevServer\", \"org.example:extra:1.0\") }",
        "tasks.register(\"printArgs\") {",
        "  val args = tasks.named<JavaExec>(\"appRun\").map { t -> t.argumentProviders.flatMap { it.asArguments() } }",
        "  val deps = configurations.named(\"berliozDevServer\").map { c ->",
        "    c.allDependencies.map { \"${it.group}:${it.name}:${it.version}\" } }",
        "  doLast { println(\"ARGS=\" + args.get()); println(\"DEPS=\" + deps.get()) }",
        "}",
        ""));

    String output = run(gradleVersion, "printArgs").getOutput();
    assertTrue(output.contains("--module=ee8-annotations, --module=forwarded, --module=session-store-file, --session-store="
        + projectDir.toRealPath().resolve("build/berlioz-dev/sessions")), output);
    // The launcher is kept when the app adds its own jars to the server
    assertTrue(output.contains("org.pageseeder.berlioz:berlioz-dev-server:"), output);
    assertTrue(output.contains("org.eclipse.jetty.ee8:jetty-ee8-annotations:"), output);
    assertTrue(output.contains("org.example:extra:1.0"), output);

    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "berliozDev { jettyModules.add(\"gzip\") }",
        "tasks.register(\"printArgs\") {",
        "  val args = tasks.named<JavaExec>(\"appRun\").map { t -> t.argumentProviders.flatMap { it.asArguments() } }",
        "  doLast { println(args.get()) }",
        "}",
        ""));
    String failure = runner(gradleVersion, "printArgs").buildAndFail().getOutput();
    assertTrue(failure.contains("Unsupported Jetty module 'gzip' in berliozDev.jettyModules"), failure);
  }

  @ParameterizedTest(name = "Gradle {0}")
  @MethodSource("gradleVersions")
  void keepsSessionsWhenRequested(String gradleVersion) throws IOException {
    Files.createDirectories(projectDir.resolve("src/main/webapp"));
    Files.writeString(projectDir.resolve("settings.gradle.kts"), "rootProject.name = \"sample\"\n");
    String printArgs = String.join("\n",
        "tasks.register(\"printArgs\") {",
        "  val args = tasks.named<JavaExec>(\"appRun\").map { t -> t.argumentProviders.flatMap { it.asArguments() } }",
        "  doLast { println(\"ARGS=\" + args.get()) }",
        "}",
        "");
    Files.writeString(projectDir.resolve("build.gradle.kts"),
        "plugins { id(\"org.pageseeder.berlioz-dev\") }\n" + printArgs);
    String output = run(gradleVersion, "printArgs").getOutput();
    assertTrue(!output.contains("--sessions="), output);

    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "berliozDev { persistentSessions.set(true) }",
        printArgs));
    output = run(gradleVersion, "printArgs", "--configuration-cache").getOutput();
    assertTrue(output.contains("--sessions=" + projectDir.toRealPath().resolve("build/berlioz-dev/sessions")), output);
    assertTrue(!output.contains("--module=session-store-file"), output);
    output = run(gradleVersion, "jettyConfig").getOutput();
    assertTrue(!output.contains("session-store-file"), output);
  }

  @ParameterizedTest(name = "Gradle {0}")
  @MethodSource("gradleVersions")
  void comparesJettyConfigurationWithDockerfile(String gradleVersion) throws IOException {
    Files.writeString(projectDir.resolve("settings.gradle.kts"), "rootProject.name = \"sample\"\n");
    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "berliozDev { jettyModules.add(\"forwarded\") }",
        ""));
    Files.writeString(projectDir.resolve("Dockerfile"), String.join("\n",
        "FROM jetty:" + BerliozDevPlugin.jettyVersion() + "-jre21",
        "RUN java -jar \"$JETTY_HOME/start.jar\" --create-start-ini \\",
        " --add-modules=server,ee8-deploy,http,forwarded,ee8-annotations,ee8-webapp \\",
        " jetty.httpConfig.sendServerVersion=false",
        ""));

    BuildResult result = run(gradleVersion, "jettyConfig", "--configuration-cache");
    String output = result.getOutput();
    assertTrue(output.contains("--add-modules=server,http,ssl,https,ee8-deploy,ee8-webapp,forwarded"), output);
    assertTrue(output.contains("= Jetty " + BerliozDevPlugin.jettyVersion()), output);
    assertTrue(output.contains("= forwarded"), output);
    assertTrue(output.contains("! ee8-annotations: Dockerfile only"), output);
    assertTrue(output.contains("1 difference (!)"), output);
    assertTrue(output.contains("Configuration cache entry stored"), output);
    // Not up to date: it reads the Dockerfile each time
    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "berliozDev { jettyModules.addAll(\"forwarded\", \"ee8-annotations\") }",
        ""));
    output = run(gradleVersion, "jettyConfig", "--configuration-cache").getOutput();
    assertTrue(output.contains("No difference"), output);

    Files.delete(projectDir.resolve("Dockerfile"));
    output = run(gradleVersion, "jettyConfig").getOutput();
    assertTrue(output.contains("No Dockerfile to compare with"), output);
  }

  @ParameterizedTest(name = "Gradle {0}")
  @MethodSource("gradleVersions")
  void replacesTokensInWar(String gradleVersion) throws IOException {
    Files.writeString(projectDir.resolve("settings.gradle.kts"), "rootProject.name = \"sample\"\n");
    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "version = \"1.2.3\"",
        ""));
    Path config = projectDir.resolve("src/main/webapp/WEB-INF/config");
    Files.createDirectories(config);
    Files.writeString(config.resolve("config.xml"), "<app version=\"@APP_VERSION@\" date=\"@APP_DATE@\"/>");
    Files.writeString(config.resolve("other.xml"), "<app version=\"@APP_VERSION@\"/>");

    run(gradleVersion, "war", "--configuration-cache");

    try (ZipFile war = new ZipFile(projectDir.resolve("build/libs/sample-1.2.3.war").toFile())) {
      String filtered = new String(war.getInputStream(war.getEntry("WEB-INF/config/config.xml")).readAllBytes());
      String unfiltered = new String(war.getInputStream(war.getEntry("WEB-INF/config/other.xml")).readAllBytes());
      assertEquals("<app version=\"1.2.3\" date=\"" + LocalDate.now() + "\"/>", filtered);
      assertTrue(unfiltered.contains("@APP_VERSION@"), unfiltered);
    }
  }

  @ParameterizedTest(name = "Gradle {0}")
  @MethodSource("gradleVersions")
  void addsTokensAndFilteredFilesToTheDefaults(String gradleVersion) throws IOException {
    Files.writeString(projectDir.resolve("settings.gradle.kts"), "rootProject.name = \"sample\"\n");
    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "version = \"1.2.3\"",
        "berliozDev {",
        "  tokens.put(\"BUILD_ENV\", \"local\")",
        "  filteredFiles.add(\"WEB-INF/config/other.xml\")",
        "}",
        ""));
    Path config = projectDir.resolve("src/main/webapp/WEB-INF/config");
    Files.createDirectories(config);
    Files.writeString(config.resolve("config.xml"), "<app version=\"@APP_VERSION@\" env=\"@BUILD_ENV@\"/>");
    Files.writeString(config.resolve("other.xml"), "<app version=\"@APP_VERSION@\"/>");

    run(gradleVersion, "war", "--configuration-cache");

    try (ZipFile war = new ZipFile(projectDir.resolve("build/libs/sample-1.2.3.war").toFile())) {
      String filtered = new String(war.getInputStream(war.getEntry("WEB-INF/config/config.xml")).readAllBytes());
      String added = new String(war.getInputStream(war.getEntry("WEB-INF/config/other.xml")).readAllBytes());
      assertEquals("<app version=\"1.2.3\" env=\"local\"/>", filtered);
      assertEquals("<app version=\"1.2.3\"/>", added);
    }
  }

  @ParameterizedTest(name = "Gradle {0}")
  @MethodSource("gradleVersions")
  void runsWarAsPackaged(String gradleVersion) throws IOException {
    Files.createDirectories(projectDir.resolve("src/main/webapp"));
    Files.writeString(projectDir.resolve("settings.gradle.kts"), "rootProject.name = \"sample\"\n");
    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "version = \"1.2.3\"",
        "// No repository to resolve the launcher from: the task is still stored in the configuration cache",
        "tasks.named<JavaExec>(\"appRunWar\") { classpath = files() }",
        "tasks.register(\"printArgs\") {",
        "  val args = tasks.named<JavaExec>(\"appRunWar\").map { t -> t.argumentProviders.flatMap { it.asArguments() } }",
        "  doLast { println(\"ARGS=\" + args.get()) }",
        "}",
        ""));

    BuildResult tasks = run(gradleVersion, "tasks", "--group=berlioz", "--configuration-cache");
    assertTrue(tasks.getOutput().contains("appRunWar - "), tasks.getOutput());
    assertTrue(!tasks.getOutput().contains("appRunWarDebug"), tasks.getOutput());

    // The WAR is built first
    String dryRun = run(gradleVersion, "appRunWar", "--dry-run", "--configuration-cache").getOutput();
    assertTrue(dryRun.contains(":war SKIPPED"), dryRun);
    assertTrue(dryRun.contains(":appRunWar SKIPPED"), dryRun);

    String output = run(gradleVersion, "printArgs").getOutput();
    Path root = projectDir.toRealPath();
    assertTrue(output.contains("--war=" + root.resolve("build/libs/sample-1.2.3.war")), output);
    assertTrue(output.contains("--temp-dir=" + root.resolve("build/berlioz-dev/appRunWar")), output);
    // Everything else is in the WAR
    assertTrue(!output.contains("--webapp"), output);
    assertTrue(!output.contains("--classpath"), output);
    assertTrue(!output.contains("--webinf-lib"), output);
    assertTrue(!output.contains("--token"), output);
  }

  @ParameterizedTest(name = "Gradle {0}")
  @MethodSource("gradleVersions")
  void resolvesConsoleColors(String gradleVersion) throws IOException {
    Files.createDirectories(projectDir.resolve("src/main/webapp"));
    Files.writeString(projectDir.resolve("settings.gradle.kts"), "rootProject.name = \"sample\"\n");
    // Nested, as in JavaExec, so that the arguments are computed when the task runs
    String printArgs = String.join("\n",
        "abstract class PrintArgs : DefaultTask() {",
        "  @get:Nested abstract val argumentProviders: ListProperty<CommandLineArgumentProvider>",
        "  @TaskAction fun print() { println(\"ARGS=\" + argumentProviders.get().flatMap { it.asArguments() }) }",
        "}",
        "tasks.register<PrintArgs>(\"printArgs\") {",
        "  argumentProviders.addAll(tasks.named<JavaExec>(\"appRun\").map { it.jvmArgumentProviders + it.argumentProviders })",
        "}",
        "");
    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "berliozDev { jvmArgs.add(\"-Dberlioz.color=never\") }",
        printArgs));
    Map<String, String> env = environment(null);

    String output = colorRun(gradleVersion, env, "--console=plain");
    assertTrue(output.contains("--color=never"), output);
    assertTrue(output.contains("-Dberlioz.color=never, -Dberlioz.console=normal, -Dberlioz.color=never"), output);
    assertTrue(output.contains("Configuration cache entry stored"), output);
    // A different console with the same configuration cache entry
    output = colorRun(gradleVersion, env, "--console=rich");
    assertTrue(output.contains("Configuration cache entry reused"), output);
    assertTrue(output.contains("--color=always"), output);
    // The app's JVM arguments come last, so they can override it
    assertTrue(output.contains("-Dberlioz.color=always, -Dberlioz.console=normal, -Dberlioz.color=never"), output);
    output = colorRun(gradleVersion, environment("1"), "--console=rich");
    assertTrue(output.contains("--color=never"), output);
    // An empty NO_COLOR does not count
    output = colorRun(gradleVersion, environment(""), "--console=rich");
    assertTrue(output.contains("--color=always"), output);

    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "berliozDev { color.set(\"Always\") }",
        printArgs));
    output = colorRun(gradleVersion, environment("1"), "--console=plain");
    assertTrue(output.contains("--color=always"), output);
    assertTrue(output.contains("-Dberlioz.color=always"), output);

    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "berliozDev { color.set(\"sometimes\") }",
        printArgs));
    String failure = runner(gradleVersion, "printArgs").withEnvironment(env).buildAndFail().getOutput();
    assertTrue(failure.contains("Unsupported value 'sometimes' for berliozDev.color: expected auto, always, never"), failure);
  }

  @ParameterizedTest(name = "Gradle {0}")
  @MethodSource("gradleVersions")
  void passesConsoleLevel(String gradleVersion) throws IOException {
    Files.createDirectories(projectDir.resolve("src/main/webapp"));
    Files.writeString(projectDir.resolve("settings.gradle.kts"), "rootProject.name = \"sample\"\n");
    String printArgs = String.join("\n",
        "tasks.register(\"printArgs\") {",
        "  val jvm = tasks.named<JavaExec>(\"appRunWar\").map { t -> t.jvmArgumentProviders.flatMap { it.asArguments() } }",
        "  doLast { println(\"JVM=\" + jvm.get()) }",
        "}",
        "");
    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "berliozDev {",
        "  console.set(\"Verbose\")",
        "  jvmArgs.add(\"-Dberlioz.console=quiet\")",
        "}",
        printArgs));
    String output = run(gradleVersion, "printArgs", "--configuration-cache").getOutput();
    // In lower case, before the app's JVM arguments, so they can override it
    assertTrue(output.contains("-Dberlioz.console=verbose, -Dberlioz.console=quiet"), output);

    Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
        "plugins { id(\"org.pageseeder.berlioz-dev\") }",
        "berliozDev { console.set(\"loud\") }",
        printArgs));
    String failure = runner(gradleVersion, "printArgs").buildAndFail().getOutput();
    assertTrue(failure.contains("Unsupported value 'loud' for berliozDev.console: expected quiet, normal, verbose, legacy"),
        failure);
  }

  @ParameterizedTest(name = "Gradle {0}")
  @MethodSource("gradleVersions")
  void colorsPluginMessages(String gradleVersion) throws IOException {
    Files.createDirectories(projectDir.resolve("src/main/webapp"));
    Files.writeString(projectDir.resolve("settings.gradle.kts"), "rootProject.name = \"sample\"\n");
    Files.writeString(projectDir.resolve(".env"), "FOO=bar\n");
    String lavender = "\u001B[38;5;147m";
    String yellow = "\u001B[33m";
    String reset = "\u001B[0m";
    try (ServerSocket held = new ServerSocket()) {
      held.bind(new InetSocketAddress(0));
      int port = held.getLocalPort();
      // Fails right after the plugin's actions, without starting a server
      Files.writeString(projectDir.resolve("build.gradle.kts"), String.join("\n",
          "plugins { id(\"org.pageseeder.berlioz-dev\") }",
          "berliozDev {",
          "  color.set(\"always\")",
          "  httpPort.set(" + port + ")",
          "  env.set(layout.projectDirectory.file(\".env\"))",
          "  requiredEnv.add(\"MISSING_VAR\")",
          "}",
          "tasks.named<JavaExec>(\"appRun\") {",
          "  classpath = files()",
          "  mainClass.set(\"does.not.Exist\")",
          "}",
          ""));

      // The port is held: the check fails before anything else
      String output = runner(gradleVersion, "appRun", "--configuration-cache").buildAndFail().getOutput();
      assertTrue(output.contains(yellow + "[WARNING] Unable to start the Berlioz dev server: port(s) already in use:"
          + reset), output);
      assertTrue(output.contains(yellow + "  " + port + " (HTTP, " + lavender + "berliozDev { httpPort }" + reset
          + yellow + ")"), output);

      held.close();
      output = runner(gradleVersion, "appRun", "--configuration-cache").buildAndFail().getOutput();
      assertTrue(output.contains("Loaded 1 environment variable(s) from " + projectDir.toRealPath().resolve(".env")
          + ": " + lavender + "FOO" + reset), output);
      assertTrue(output.contains(yellow + "[WARNING] Missing environment variable(s): " + lavender + "MISSING_VAR"
          + reset + yellow + reset), output);
    }
  }

  /** Runs {@code printArgs} with the configuration cache and returns its output without escape codes. */
  private String colorRun(String gradleVersion, Map<String, String> env, String console) {
    return runner(gradleVersion, "printArgs", "--configuration-cache", console).withEnvironment(env).build()
        .getOutput().replaceAll("\u001B\\[[0-9;]*[A-Za-z]", "");
  }

  /** The environment of the tests, with a terminal that supports colors and the given {@code NO_COLOR}. */
  private static Map<String, String> environment(String noColor) {
    Map<String, String> env = new HashMap<>(System.getenv());
    env.put("TERM", "xterm-256color");
    env.remove("NO_COLOR");
    if (noColor != null) env.put("NO_COLOR", noColor);
    return env;
  }

  private BuildResult run(String gradleVersion, String... arguments) {
    return runner(gradleVersion, arguments).build();
  }

  private GradleRunner runner(String gradleVersion, String... arguments) {
    GradleRunner runner = GradleRunner.create()
        .withProjectDir(projectDir.toFile())
        .withPluginClasspath()
        .withArguments(arguments);
    if (!CURRENT.equals(gradleVersion)) {
      runner.withGradleVersion(gradleVersion);
    }
    return runner;
  }

}
