package org.pageseeder.berlioz.dev.gradle;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.ConfigurationContainer;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.plugins.WarPlugin;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.bundling.War;
import org.gradle.jvm.toolchain.JavaToolchainService;
import org.gradle.util.GradleVersion;

/**
 * Runs a Berlioz web application locally on embedded Jetty 12 (EE8), as a replacement for Gretty.
 *
 * <p>Applies the {@code war} plugin and adds:
 * <ul>
 *   <li>the {@code berliozDev} extension (see {@link BerliozDevExtension})</li>
 *   <li>the {@code berliozDevServer} configuration: the launcher and Jetty</li>
 *   <li>{@code appRun}: runs the web application in place</li>
 *   <li>{@code appRunDebug}: same, with a JDWP agent listening on the debug port</li>
 *   <li>{@code appRunWar}: builds the WAR and runs it as packaged (no reload)</li>
 *   <li>{@code jettyConfig}: shows the Jetty configuration of {@code appRun} and compares it with the
 *       Dockerfile</li>
 * </ul>
 *
 * <p>The run tasks can load environment variables from a {@code .env} file (see
 * {@link BerliozDevExtension#getEnv()}).
 *
 * <p>Tokens such as {@code @APP_VERSION@} are replaced in the filtered files of the WAR and of the
 * web application run locally (see {@link BerliozDevExtension#getTokens()}).
 *
 * <p>The web application classpath is the same as the WAR's WEB-INF/classes and WEB-INF/lib:
 * the main output plus the runtime classpath, without {@code providedRuntime} dependencies
 * (Jetty provides the servlet API). The jars are laid out in {@code build/berlioz-dev/<task>-lib/WEB-INF/lib},
 * combined with the webapp directory, so that the web application can list them as in the WAR.
 *
 * <p>Requires Gradle {@value #MINIMUM_GRADLE_VERSION} or later.
 */
public abstract class BerliozDevPlugin implements Plugin<Project> {

  /** Name of the extension: {@value}. */
  public static final String EXTENSION_NAME = "berliozDev";

  /** Name of the configuration of the launcher, Jetty and optional module jars: {@value}. */
  public static final String CONFIGURATION_NAME = "berliozDevServer";

  /** Main class of the launcher, run in the server JVM. */
  public static final String LAUNCHER_MAIN_CLASS = "org.pageseeder.berlioz.dev.server.DevServer";

  /** The oldest Gradle version the functional tests run against. */
  public static final String MINIMUM_GRADLE_VERSION = "8.5";

  /** Name of the task comparing the Jetty configuration with the Dockerfile: {@value}. */
  public static final String JETTY_CONFIG_TASK_NAME = "jettyConfig";

  private static final String LAUNCHER_MODULE = "org.pageseeder.berlioz:berlioz-dev-server";

  /**
   * Creates the plugin; Gradle instantiates it when it is applied.
   *
   * <p>Public, not protected: Gradle's instantiator only uses public constructors.
   */
  @SuppressWarnings("java:S5993")
  public BerliozDevPlugin() {
  }

  @Override
  public void apply(Project project) {
    checkGradleVersion(GradleVersion.current());
    project.getPluginManager().apply(WarPlugin.class);
    ProjectLayout layout = project.getLayout();

    BerliozDevExtension extension = project.getExtensions().create(EXTENSION_NAME, BerliozDevExtension.class);
    extension.getHostname().convention("localhost");
    extension.getHttpPort().convention(8080);
    extension.getHttpsEnabled().convention(true);
    extension.getHttpsPort().convention(8443);
    extension.getDebugPort().convention(5005);
    extension.getContextPath().convention("/");
    extension.getWebappDirectory().convention(layout.getProjectDirectory().dir("src/main/webapp"));
    extension.getKeystore().convention(layout.getBuildDirectory().file("berlioz-dev/keystore.p12"));
    extension.getJettyLog().convention(layout.getBuildDirectory().file("berlioz-dev/jetty.log"));
    String today = LocalDate.now(ZoneId.systemDefault()).format(DateTimeFormatter.ISO_DATE);
    // Initial values rather than conventions, so that put(...) and add(...) keep the defaults
    // (on a property that only has a convention, Gradle drops it; append(...) needs Gradle 8.7)
    extension.getTokens().set(project.provider(() ->
        Map.of("APP_VERSION", project.getVersion().toString(), "APP_DATE", today)));
    extension.getFilteredFiles().set(List.of("WEB-INF/config/config.xml"));
    extension.getJettyModules().convention(Set.of());
    extension.getPersistentSessions().convention(false);
    extension.getDockerfile().convention(layout.getProjectDirectory().file("Dockerfile"));
    extension.getColor().convention("auto");
    extension.getConsole().convention("normal");

    project.getTasks().named(WarPlugin.WAR_TASK_NAME, War.class, war -> {
      war.getInputs().property("berliozDev.tokens", extension.getTokens());
      war.getInputs().property("berliozDev.filteredFiles", extension.getFilteredFiles());
      war.eachFile(new ReplaceTokensAction(extension.getTokens(), extension.getFilteredFiles()));
    });

    Configuration server = createServerConfiguration(project, extension);

    RunTaskContext context = new RunTaskContext(project, extension, server,
        project.getExtensions().getByType(SourceSetContainer.class).getByName(SourceSet.MAIN_SOURCE_SET_NAME),
        project.getConfigurations(),
        project.getExtensions().getByType(JavaPluginExtension.class),
        project.getExtensions().getByType(JavaToolchainService.class));
    registerRunTask(context, "appRun", "Runs the web application on embedded Jetty", RunMode.EXPLODED);
    registerRunTask(context, "appRunDebug", "Runs the web application on embedded Jetty with a debugger port",
        RunMode.DEBUG);
    registerRunTask(context, "appRunWar", "Builds the WAR and runs it on embedded Jetty", RunMode.WAR);

    project.getTasks().register(JETTY_CONFIG_TASK_NAME, JettyConfigTask.class, task -> {
      task.setGroup("berlioz");
      task.setDescription("Shows the Jetty configuration of appRun and compares it with the Dockerfile");
      task.getJettyModules().set(extension.getJettyModules());
      task.getHttpsEnabled().set(extension.getHttpsEnabled());
      task.getPersistentSessions().set(extension.getPersistentSessions());
      task.getWebInfIncludeJarPattern().set(extension.getWebInfIncludeJarPattern());
      task.getJettyVersion().set(extension.getJettyVersion().orElse(jettyVersion()));
      task.getDockerfile().set(extension.getDockerfile());
    });
  }

  private static Configuration createServerConfiguration(Project project, BerliozDevExtension extension) {
    Configuration server = project.getConfigurations().create(CONFIGURATION_NAME, c -> {
      c.setDescription("Embedded Jetty launcher used by the appRun tasks");
      c.setCanBeConsumed(false);
      c.setCanBeResolved(true);
    });
    // Always added (not a default dependency), so that the app can add its own jars to the server
    // without having to declare the launcher again
    server.getDependencies().addLater(project.provider(() ->
        project.getDependencies().create(LAUNCHER_MODULE + ":" + pluginVersion())));
    // The jars of the optional Jetty modules, with the launcher's Jetty version (or berliozDev.jettyVersion below)
    server.getDependencies().addAllLater(project.getObjects().listProperty(Dependency.class).value(
        extension.getJettyModules().map(names -> JettyModule.resolve(names).stream()
            .flatMap(module -> module.artifact().stream())
            .map(artifact -> project.getDependencies().create(artifact + ":" + jettyVersion()))
            .toList())));
    Provider<String> jettyVersion = extension.getJettyVersion();
    server.getResolutionStrategy().eachDependency(details -> {
      String group = details.getRequested().getGroup();
      boolean isJetty = group.equals("org.eclipse.jetty") || group.startsWith("org.eclipse.jetty.ee");
      if (isJetty && jettyVersion.isPresent()) {
        details.useVersion(jettyVersion.get());
        details.because("berliozDev.jettyVersion");
      }
    });
    return server;
  }

  /** How a run task serves the web application. */
  private enum RunMode {
    /** The webapp directory and the classpath, reloading webapp files. */
    EXPLODED,
    /** Same as {@link #EXPLODED}, with a debugger port. */
    DEBUG,
    /** The WAR built by the {@code war} task, as packaged. */
    WAR
  }

  /** What the run tasks are configured from, when they are configured (never used by task actions). */
  private record RunTaskContext(Project project, BerliozDevExtension extension, Configuration server,
                                SourceSet main, ConfigurationContainer configurations,
                                JavaPluginExtension java, JavaToolchainService toolchains) {
  }

  private static void registerRunTask(RunTaskContext context, String name, String description, RunMode mode) {
    Project project = context.project();
    BerliozDevExtension extension = context.extension();
    project.getTasks().register(name, JavaExec.class, task -> {
      task.setGroup("berlioz");
      task.setDescription(description);
      task.setClasspath(context.server());
      task.getMainClass().set(LAUNCHER_MAIN_CLASS);
      task.getJavaLauncher().convention(context.toolchains().launcherFor(context.java().getToolchain()));
      task.setWorkingDir(project.getProjectDir());
      // Lets the launcher stop when ENTER is pressed
      task.doFirst(new StopLineInput.Apply());
      ConsoleColor color = consoleColor(project, extension);
      task.doFirst(new LoadEnvAction(extension.getEnv(), extension.getRequiredEnv(), color));

      // Before forking the server JVM (doFirst prepends, so this runs first), and once it has exited
      Provider<Integer> httpsPort = httpsPort(project, extension);
      boolean debug = mode == RunMode.DEBUG;
      Provider<Integer> debugPort = debug
          ? extension.getDebugPort()
          : project.getProviders().provider(() -> null);
      task.doFirst(new CheckPortsAction(extension.getHttpPort(), httpsPort, debugPort,
          CheckPortsAction.When.BEFORE_START, color));
      task.doLast(new CheckPortsAction(extension.getHttpPort(), httpsPort, debugPort,
          CheckPortsAction.When.AFTER_STOP, color));

      task.getJvmArgumentProviders().add(jvmArguments(project, extension, color));
      task.getArgumentProviders().add(serverArguments(context, name, mode, httpsPort, color));

      if (debug) {
        task.debugOptions(options -> {
          options.getEnabled().set(true);
          options.getPort().set(extension.getDebugPort());
          options.getServer().set(true);
          options.getSuspend().set(false);
        });
      }
    });
  }

  /** The HTTPS port, absent when HTTPS is disabled. */
  private static Provider<Integer> httpsPort(Project project, BerliozDevExtension extension) {
    return extension.getHttpsEnabled().flatMap(enabled -> Boolean.TRUE.equals(enabled)
        ? extension.getHttpsPort()
        : project.getProviders().provider(() -> null));
  }

  /** Resolved when the task runs (see ConsoleColor), for the launcher, the web application and the plugin's messages. */
  private static ConsoleColor consoleColor(Project project, BerliozDevExtension extension) {
    ConsoleColor color = project.getObjects().newInstance(ConsoleColor.class);
    color.getSetting().set(extension.getColor());
    color.getNoColor().set(project.getProviders().environmentVariable("NO_COLOR"));
    color.getTerm().set(project.getProviders().environmentVariable("TERM"));
    return color;
  }

  private static DevServerJvmArguments jvmArguments(Project project, BerliozDevExtension extension,
                                                    ConsoleColor color) {
    DevServerJvmArguments jvmArguments = project.getObjects().newInstance(DevServerJvmArguments.class);
    jvmArguments.getMode().set(extension.getMode());
    jvmArguments.getAppdata().set(extension.getAppdata());
    jvmArguments.getColor().set(color);
    jvmArguments.getConsole().set(extension.getConsole());
    jvmArguments.getJvmArgs().set(extension.getJvmArgs());
    return jvmArguments;
  }

  private static DevServerArguments serverArguments(RunTaskContext context, String name, RunMode mode,
                                                    Provider<Integer> httpsPort, ConsoleColor color) {
    Project project = context.project();
    BerliozDevExtension extension = context.extension();
    DevServerArguments arguments = project.getObjects().newInstance(DevServerArguments.class);
    if (mode == RunMode.WAR) {
      // Also makes the task depend on the war task
      arguments.getWar().set(project.getTasks().named(WarPlugin.WAR_TASK_NAME, War.class)
          .flatMap(War::getArchiveFile));
    } else {
      setExplodedWebapp(arguments, context, name);
    }
    arguments.getContextPath().set(extension.getContextPath());
    arguments.getHostname().set(extension.getHostname());
    arguments.getHttpPort().set(extension.getHttpPort());
    arguments.getHttpsPort().set(httpsPort);
    arguments.getKeystore().set(extension.getKeystore());
    arguments.getWebInfIncludeJarPattern().set(extension.getWebInfIncludeJarPattern());
    arguments.getTempDirectory().set(project.getLayout().getBuildDirectory().dir("berlioz-dev/" + name));
    arguments.getJettyLog().set(extension.getJettyLog());
    arguments.getJettyModules().set(extension.getJettyModules());
    arguments.getRequestLog().set(project.getLayout().getBuildDirectory().file("berlioz-dev/request.log"));
    arguments.getPersistentSessions().set(extension.getPersistentSessions());
    arguments.getSessionStore().set(project.getLayout().getBuildDirectory().dir("berlioz-dev/sessions"));
    arguments.getColor().set(color);
    return arguments;
  }

  /** The webapp directory, tokens and classpath of {@code appRun} and {@code appRunDebug}. */
  private static void setExplodedWebapp(DevServerArguments arguments, RunTaskContext context, String name) {
    Project project = context.project();
    BerliozDevExtension extension = context.extension();
    ConfigurationContainer configurations = context.configurations();
    SourceSet main = context.main();
    // Serve a synchronised copy when there are tokens to replace, otherwise the source in place
    Provider<Boolean> staged = extension.getTokens().zip(extension.getFilteredFiles(),
        (tokens, files) -> !tokens.isEmpty() && !files.isEmpty());
    arguments.getWebappSource().set(staged.flatMap(s -> Boolean.TRUE.equals(s)
        ? extension.getWebappDirectory()
        : project.getObjects().directoryProperty()));
    arguments.getWebappDirectory().set(staged.flatMap(s -> Boolean.TRUE.equals(s)
        ? project.getLayout().getBuildDirectory().dir("berlioz-dev/webapp")
        : extension.getWebappDirectory()));
    arguments.getTokens().set(extension.getTokens());
    arguments.getFilteredFiles().set(extension.getFilteredFiles());
    arguments.getWebappClasspath().from(main.getOutput(),
        configurations.named(main.getRuntimeClasspathConfigurationName())
            .map(runtime -> runtime.minus(configurations.getByName(WarPlugin.PROVIDED_RUNTIME_CONFIGURATION_NAME))));
    // Not in the temp directory, which Jetty deletes at each start and stop
    arguments.getWebInfLib().set(project.getLayout().getBuildDirectory().dir("berlioz-dev/" + name + "-lib"));
  }

  private static String pluginVersion() {
    return buildProperty("version");
  }

  /** The Jetty version of the launcher released with this plugin. */
  static String jettyVersion() {
    return buildProperty("jettyVersion");
  }

  private static String buildProperty(String name) {
    Properties properties = new Properties();
    try (InputStream in = BerliozDevPlugin.class.getResourceAsStream("berlioz-dev.properties")) {
      if (in == null) throw new IllegalStateException("Missing berlioz-dev.properties");
      properties.load(in);
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
    return properties.getProperty(name);
  }

  /**
   * Fails with a clear message rather than an obscure API error when Gradle is too old.
   */
  static void checkGradleVersion(GradleVersion version) {
    if (version.getBaseVersion().compareTo(GradleVersion.version(MINIMUM_GRADLE_VERSION)) < 0) {
      throw new GradleException("The org.pageseeder.berlioz-dev plugin requires Gradle " + MINIMUM_GRADLE_VERSION
          + " or later, this build uses " + version.getVersion() + ". Upgrade the Gradle wrapper, for example with"
          + " ./gradlew wrapper --gradle-version=" + MINIMUM_GRADLE_VERSION);
    }
  }

}
