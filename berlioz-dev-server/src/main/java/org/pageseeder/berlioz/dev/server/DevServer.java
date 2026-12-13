package org.pageseeder.berlioz.dev.server;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.BindException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntFunction;

import org.eclipse.jetty.ee8.webapp.ClassMatcher;
import org.eclipse.jetty.ee8.webapp.WebAppContext;
import org.eclipse.jetty.server.ConnectionFactory;
import org.eclipse.jetty.server.CustomRequestLog;
import org.eclipse.jetty.server.ForwardedRequestCustomizer;
import org.eclipse.jetty.server.HttpConfiguration;
import org.eclipse.jetty.server.HttpConnectionFactory;
import org.eclipse.jetty.server.SecureRequestCustomizer;
import org.eclipse.jetty.server.RequestLogWriter;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.SslConnectionFactory;
import org.eclipse.jetty.util.resource.ResourceFactory;
import org.eclipse.jetty.util.ssl.SslContextFactory;

/**
 * Runs a Berlioz web application on embedded Jetty 12 (EE8, javax.servlet) for local development.
 *
 * <p>An exploded web application ({@code webapp}) is served from its source directory, or from a
 * staging copy kept in sync with it when tokens must be replaced, so changes to XSLT, configuration
 * and static files are picked up without a restart; classes and libraries are added to the web
 * application class loader from the given classpath, like WEB-INF/classes; with {@code webinf-lib},
 * its jars are laid out in a {@code WEB-INF/lib} directory combined with the web application, as in
 * the WAR, so that the web application can list them.
 *
 * <p>A WAR file ({@code war}) is served as packaged: Jetty extracts it into {@code temp-dir/webapp},
 * emptied at each start, and nothing is reloaded while the server runs.
 *
 * <p>Options are given as {@code --name=value} arguments:
 * <ul>
 *   <li>{@code webapp}: the web application directory to serve (either this or {@code war} is required)</li>
 *   <li>{@code war}: the WAR file to serve instead of a directory ({@code webapp-source},
 *       {@code token} and {@code filter} do not apply, tokens being replaced when the WAR is built)</li>
 *   <li>{@code webapp-source}: if set, this directory is mirrored into {@code webapp} and kept
 *       in sync while the server runs, replacing tokens in the filtered files</li>
 *   <li>{@code token} (repeatable): a {@code NAME=value} pair; {@code @NAME@} is replaced by the
 *       value in filtered files</li>
 *   <li>{@code filter} (repeatable): an Ant-style pattern of the files in which tokens are
 *       replaced, relative to the web application (e.g. {@code WEB-INF/config/config.xml})</li>
 *   <li>{@code classpath}: the web application classpath, using the platform path separator</li>
 *   <li>{@code webinf-lib}: if set, a directory, emptied at each start, in which the jars of the
 *       classpath are laid out as {@code WEB-INF/lib} (hard-linked, or copied) and combined with the
 *       web application directory; otherwise they are only added to the class loader</li>
 *   <li>{@code context-path}: defaults to {@code /}</li>
 *   <li>{@code hostname}: the host name of the URLs printed at startup and of the self-signed
 *       certificate; defaults to {@code localhost}</li>
 *   <li>{@code http-port}: defaults to 8080</li>
 *   <li>{@code https-port}: HTTPS is disabled unless set</li>
 *   <li>{@code keystore}: the PKCS12 keystore for HTTPS, created with a self-signed certificate
 *       for the host name and localhost if it does not exist, or created again if it is a
 *       certificate made by this launcher for another host name</li>
 *   <li>{@code keystore-password}: defaults to {@code berlioz-dev}</li>
 *   <li>{@code webinf-include-jar-pattern}: which jars are scanned for web fragments and
 *       META-INF/resources</li>
 *   <li>{@code temp-dir}: the Jetty temporary directory for the web application (where a WAR
 *       is extracted)</li>
 *   <li>{@code jetty-log}: the file Jetty logs to, emptied at startup, its warnings and errors
 *       still being printed on standard error; defaults to standard error only (the logs of a
 *       web application with its own SLF4J binding are not affected)</li>
 *   <li>{@code module} (repeatable): an optional Jetty module, named as in {@code start.jar}:
 *       {@code ee8-annotations} (its jar must be on the classpath, Jetty then enables it),
 *       {@code forwarded}, {@code requestlog} (requires {@code request-log}) or
 *       {@code session-store-file} (requires {@code session-store})</li>
 *   <li>{@code request-log}: the request log file of the {@code requestlog} module, emptied at startup</li>
 *   <li>{@code session-store}: the session directory of the {@code session-store-file} module</li>
 *   <li>{@code sessions}: if set, sessions are saved in this directory and kept across restarts, as with
 *       the {@code session-store-file} module (which this directory takes precedence over); it is made
 *       private to the user where possible, sessions that can no longer be read are deleted, and they are kept in memory if the directory cannot be used</li>
 *   <li>{@code color}: {@code always} to color the launcher's console output (ANSI escape codes), or
 *       {@code never}, the default; the plugin decides, since this JVM's output is a pipe</li>
 * </ul>
 *
 * <p>Press ENTER to stop the server (end of input is ignored, so it keeps running when started
 * without an interactive console); it also stops on interrupt. Once stopped, it warns about any
 * port that has not been released and, when stopped with ENTER, about any non-daemon thread still
 * running (usually started by the web application and not stopped with it). These threads are
 * never terminated by the launcher: whether to wait for them or to stop the task is up to the developer.
 */
public final class DevServer {

  /** The password of the self-signed keystore created for local development (and created again when missing). */
  @SuppressWarnings("java:S2068")
  private static final String DEFAULT_KEYSTORE_PASSWORD = "berlioz-dev";

  private static final String KEY_ALIAS = "berlioz-dev";

  private static final String KEYSTORE_TYPE = "PKCS12";

  private static final String LOCALHOST = "localhost";

  private static final String OPTION_WEBAPP = "webapp";

  /** The directory of the temp directory where Jetty extracts the WAR (not the {@code webapp} option). */
  private static final String EXTRACTED_WAR_DIR = "webapp";

  /**
   * How long to wait, once the server has stopped, before reporting non-daemon threads still
   * running, so that threads about to finish are not reported. It does not delay the exit.
   */
  private static final Duration LINGERING_THREADS_GRACE = Duration.ofSeconds(2);

  /** The Jetty module for annotations: a jar the plugin adds, enabled by Jetty through its ServiceLoader. */
  private static final String MODULE_ANNOTATIONS = "ee8-annotations";

  /** The optional Jetty modules (the plugin's JettyModule). */
  private static final List<String> KNOWN_MODULES = List.of(MODULE_ANNOTATIONS, "forwarded", "requestlog",
      "session-store-file");

  private final Options options;

  /** The HTTP and HTTPS ports, with their names, checked when the server stops. */
  private final Map<Integer, String> ports = new LinkedHashMap<>();

  private String hostname;

  private int httpPort;

  private Integer httpsPort;

  private String contextPath;

  private List<String> modules;

  private Path war;

  private Path webapp;

  private WebappSync sync;

  private WebInfLib webInfLib;

  private Path jettyLog;

  private Path requestLog;

  private Path sessionStore;

  // Created once the Jetty logs are redirected, as Jetty classes may log as soon as they are loaded
  private Server server;

  private WebAppContext context;

  private DevServer(Options options) {
    this.options = options;
  }

  private static boolean isPresent(String className) {
    try {
      Class.forName(className, false, DevServer.class.getClassLoader());
      return true;
    } catch (ClassNotFoundException ex) {
      return false;
    }
  }

  /**
   * Starts the server and waits for ENTER, or the end of the standard input, to stop it; if it
   * cannot be started, reports why and exits with status 1.
   *
   * @param args the {@code --name=value} options described in the class documentation
   * @throws InterruptedException if interrupted while waiting for the server to stop
   */
  public static void main(String[] args) throws InterruptedException {
    DevServer devServer = null;
    try {
      Options options = Options.parse(args);
      // Before any output
      Console.setEnabled(parseColor(options.get("color")));
      devServer = new DevServer(options);
      devServer.startUp();
    } catch (Exception ex) {
      exitOnStartupFailure(ex, devServer);
      return;
    }
    devServer.serve();
  }

  /** Configures and starts the server. */
  private void startUp() throws Exception {
    // Before any Jetty class logs anything
    redirectJettyLog();
    resolveWebapp();
    resolveAddresses();
    modules = options.all("module");
    for (String module : modules) {
      if (!KNOWN_MODULES.contains(module)) throw new InvalidOptionException("Unsupported Jetty module: " + module);
    }
    configureServer();
    configureContext();
    server.start();
  }

  private void redirectJettyLog() throws IOException {
    String option = options.value("jetty-log");
    if (option == null) {
      // Jetty's warnings and errors are colored on the console anyway (silently left as is if not possible)
      if (Console.isEnabled()) JettyLog.colorOn(Console.stderr());
      return;
    }
    Path file = Path.of(option).toAbsolutePath();
    if (JettyLog.redirectTo(file, Console.stderr())) {
      jettyLog = file;
    } else {
      Console.warn("Unable to redirect the Jetty logs to " + file + ": Jetty is not using jetty-slf4j-impl");
    }
  }

  /**
   * Checks the WAR file, or the web application directory, mirroring its source when there is one.
   */
  private void resolveWebapp() throws IOException {
    String warOption = options.value("war");
    if (warOption != null) {
      war = Path.of(warOption).toAbsolutePath();
      if (options.contains(OPTION_WEBAPP)) {
        throw new InvalidOptionException("Options war and webapp are mutually exclusive");
      }
      if (!Files.isRegularFile(war)) throw new InvalidOptionException("WAR file not found: " + war);
      return;
    }
    webapp = Path.of(options.required(OPTION_WEBAPP)).toAbsolutePath();
    String sourceOption = options.value("webapp-source");
    if (sourceOption != null) {
      Path source = Path.of(sourceOption).toAbsolutePath();
      if (!Files.isDirectory(source)) {
        throw new InvalidOptionException("Web application source directory not found: " + source);
      }
      sync = new WebappSync(source, webapp, toTokens(options.all("token")), options.all("filter"));
      sync.mirror();
    }
    if (!Files.isDirectory(webapp)) {
      throw new InvalidOptionException("Web application directory not found: " + webapp);
    }
  }

  private void resolveAddresses() {
    String hostnameOption = options.value("hostname");
    hostname = hostnameOption == null ? LOCALHOST : hostnameOption.trim();
    httpPort = options.port("http-port", 8080);
    ports.put(httpPort, "HTTP");
    httpsPort = options.port("https-port", null);
    if (httpsPort != null) ports.put(httpsPort, "HTTPS");
    contextPath = options.getOrDefault("context-path", "/");
  }

  private void configureServer() throws IOException, InterruptedException {
    server = new Server();
    // Stopped by our own shutdown hook, so that the ports can be checked once released
    server.setStopAtShutdown(false);

    HttpConfiguration http = new HttpConfiguration();
    http.setSendServerVersion(false);
    // Before the HTTPS configuration is copied from it, as Jetty's forwarded module comes before ssl
    if (modules.contains("forwarded")) http.addCustomizer(new ForwardedRequestCustomizer());
    if (modules.contains("requestlog")) configureRequestLog();
    configureSessions();
    if (modules.contains(MODULE_ANNOTATIONS) && !isPresent("org.eclipse.jetty.ee8.annotations.AnnotationConfiguration")) {
      Console.warn("Jetty module " + Console.code(MODULE_ANNOTATIONS) + ": " + Console.code("jetty-ee8-annotations")
          + " is not on the classpath");
    }
    addConnector(httpPort, new HttpConnectionFactory(http));
    if (httpsPort != null) addHttpsConnector(http);
  }

  private void configureRequestLog() throws IOException {
    requestLog = Path.of(options.required("request-log")).toAbsolutePath();
    if (requestLog.getParent() != null) Files.createDirectories(requestLog.getParent());
    RequestLogWriter writer = new RequestLogWriter(requestLog.toString());
    writer.setAppend(false);
    server.setRequestLog(new CustomRequestLog(writer, CustomRequestLog.EXTENDED_NCSA_FORMAT));
  }

  /**
   * Persistent sessions, a local convenience ({@code sessions}), or as in production
   * ({@code session-store-file} module).
   */
  private void configureSessions() {
    String directory = options.value("sessions");
    if (directory == null && modules.contains("session-store-file")) directory = options.required("session-store");
    if (directory != null) sessionStore = Sessions.store(server, Path.of(directory));
  }

  private void addHttpsConnector(HttpConfiguration http) throws IOException, InterruptedException {
    Path keystore = Path.of(options.required("keystore")).toAbsolutePath();
    String password = options.getOrDefault("keystore-password", DEFAULT_KEYSTORE_PASSWORD);
    ensureKeystore(keystore, password, hostname);

    http.setSecureScheme("https");
    http.setSecurePort(httpsPort);
    HttpConfiguration https = new HttpConfiguration(http);
    SecureRequestCustomizer customizer = new SecureRequestCustomizer();
    // The self-signed certificate is only for the host name: allow others (e.g. a LAN IP)
    customizer.setSniHostCheck(false);
    https.addCustomizer(customizer);

    SslContextFactory.Server ssl = new SslContextFactory.Server();
    ssl.setKeyStorePath(keystore.toString());
    ssl.setKeyStoreType(KEYSTORE_TYPE);
    ssl.setKeyStorePassword(password);
    addConnector(httpsPort, new SslConnectionFactory(ssl, "http/1.1"), new HttpConnectionFactory(https));
  }

  private void addConnector(int port, ConnectionFactory... factories) {
    ServerConnector connector = new ServerConnector(server, factories);
    connector.setPort(port);
    server.addConnector(connector);
  }

  private void configureContext() throws IOException {
    context = new WebAppContext();
    context.setContextPath(contextPath);
    String classpathOption = options.value("classpath");
    List<String> classpath = classpathOption == null ? List.of() : WebInfLib.split(classpathOption);
    if (war != null) {
      context.setWar(war.toString());
    } else {
      classpath = configureBaseResource(classpath);
    }
    // The web application uses its own SLF4J binding: hide Jetty's, which it would otherwise find and fail to load
    String jettyLogging = JettyLog.implementationLocation();
    if (jettyLogging != null) context.addServerClassMatcher(new ClassMatcher(jettyLogging));
    String extra = toExtraClasspath(classpath);
    if (!extra.isEmpty()) context.setExtraClasspath(extra);
    String jarPattern = options.value("webinf-include-jar-pattern");
    if (jarPattern != null) {
      context.setAttribute("org.eclipse.jetty.server.webapp.WebInfIncludeJarPattern", jarPattern);
    }
    String tempDir = options.value("temp-dir");
    if (tempDir != null) configureTempDirectory(Path.of(tempDir).toAbsolutePath());
    // Do not lock static files (allows editing them while the server runs)
    context.setInitParameter("org.eclipse.jetty.servlet.Default.useFileMappedBuffer", "false");
    context.setThrowUnavailableOnStartupException(true);
    server.setHandler(context);
  }

  /**
   * Serves the web application directory, combined with the jars of the classpath laid out as
   * {@code WEB-INF/lib} when {@code webinf-lib} is set.
   *
   * @return the classpath entries left to add to the web application class loader
   */
  private List<String> configureBaseResource(List<String> classpath) throws IOException {
    String webInfLibOption = options.value("webinf-lib");
    if (webInfLibOption == null || classpath.isEmpty()) {
      context.setBaseResourceAsPath(webapp);
      return classpath;
    }
    webInfLib = WebInfLib.create(Path.of(webInfLibOption), classpath, webapp);
    for (String warning : webInfLib.warnings()) Console.warn(warning);
    ResourceFactory resources = context.getResourceFactory();
    // The web application first, so that its own files win
    context.setBaseResource(ResourceFactory.combine(resources.newResource(webapp),
        resources.newResource(webInfLib.root())));
    return webInfLib.extraClasspath();
  }

  private void configureTempDirectory(Path dir) throws IOException {
    Files.createDirectories(dir);
    // Jetty only extracts the WAR again if it is newer than the previous copy: always start afresh
    Path extracted = dir.resolve(EXTRACTED_WAR_DIR);
    if (war != null && !Cleanup.delete(extracted)) {
      Console.warn("Unable to empty " + extracted + ": a file in it is probably still open in"
          + " another process (on Windows, an IDE or a server still running). Jetty may serve the files of"
          + " the previous WAR: stop that process, or delete the directory, then restart.");
    }
    context.setTempDirectory(dir.toFile());
  }

  /**
   * Reports why the server could not be started, which process holds the port when it is taken,
   * then stops what was started and exits with status 1.
   *
   * @param devServer the server being started, or {@code null} if the options could not be read
   */
  private static void exitOnStartupFailure(Exception ex, DevServer devServer) {
    if (devServer != null && devServer.server != null) stopQuietly(devServer.server);
    Map<Integer, String> ports = devServer != null ? devServer.ports : Map.of();
    Console.printError(startupFailure(ex, ports, Ports::owners));
    System.exit(1);
  }

  /**
   * {@return the report of a startup failure} An {@code [ERROR]} line in red, followed by the
   * processes holding the ports when one is taken, or the stack trace in gray for an unexpected
   * failure (an invalid option is reported by its message alone).
   */
  static String startupFailure(Exception ex, Map<Integer, String> ports, IntFunction<List<String>> owners) {
    StringBuilder message = new StringBuilder("\n");
    BindException bind = findBindException(ex);
    String reason;
    if (bind != null) {
      reason = bind.getMessage();
    } else if (ex instanceof InvalidOptionException) {
      reason = ex.getMessage();
    } else {
      reason = ex.toString();
    }
    message.append(Console.error("[ERROR] Unable to start the Berlioz dev server: " + reason)).append('\n');
    if (bind != null) {
      for (Map.Entry<Integer, String> port : ports.entrySet()) {
        List<String> holders = owners.apply(port.getKey());
        if (!holders.isEmpty()) {
          message.append("  ").append(port.getKey()).append(" (").append(port.getValue()).append(") is held by ")
              .append(String.join(", ", holders)).append('\n');
        }
      }
    } else if (!(ex instanceof InvalidOptionException)) {
      StringWriter trace = new StringWriter();
      ex.printStackTrace(new PrintWriter(trace));
      message.append(Console.detail(trace.toString().stripTrailing())).append('\n');
    }
    return message.toString();
  }

  /**
   * Waits for the server to stop, with ENTER or on interrupt, once started.
   */
  private void serve() throws InterruptedException {
    // Once stopped, the web application's threads still refer to it as their context class loader
    ClassLoader webappLoader = context.getClassLoader();
    AtomicBoolean stopped = new AtomicBoolean();
    AtomicBoolean shuttingDown = new AtomicBoolean();
    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
      shuttingDown.set(true);
      stop(server, ports, stopped);
    }, "berlioz-dev-shutdown"));
    if (sync != null) sync.watch();

    String webDefaults = WebDefaults.check(context);
    if (webDefaults != null) Console.warn(webDefaults);
    Console.print(readyMessage());

    Thread console = startConsoleListener(server, ports, stopped);
    server.join();
    // On interrupt, the JVM is already exiting (and System.exit would block until the shutdown hooks are done)
    if (shuttingDown.get()) return;
    // Stopped with ENTER: let the console listener finish stopping (port check)
    if (stopped.get()) console.join();
    reportLingeringThreads(webappLoader);
  }

  /** {@return the URLs of the started server, followed by details of its configuration} */
  private String readyMessage() {
    StringBuilder ready = new StringBuilder("\n").append(Console.success("Berlioz dev server started:")).append('\n');
    ready.append("  ").append(Console.link("http://" + hostname + ':' + httpPort + contextPath)).append('\n');
    if (httpsPort != null) {
      ready.append("  ").append(Console.link("https://" + hostname + ':' + httpsPort + contextPath))
          .append("  (self-signed certificate)\n");
    }
    List<String> details = new ArrayList<>();
    if (webInfLib != null) {
      details.add("Libraries: " + webInfLib.jars().size() + " in " + webInfLib.root().resolve("WEB-INF").resolve("lib"));
    }
    if (war != null) details.add("WAR: " + war + " (rebuild and restart to apply changes)");
    if (!modules.isEmpty()) {
      details.add("Jetty modules: " + String.join(", ", modules.stream().map(Console::code).toList()));
    }
    if (jettyLog != null) details.add("Jetty logs: " + jettyLog + " (warnings and errors shown here too)");
    if (requestLog != null) details.add("Request log: " + requestLog);
    if (sessionStore != null) {
      details.add("Sessions: " + sessionStore + " (kept across restarts, attributes must be serializable)");
    }
    for (String detail : details) ready.append(Console.detail(detail)).append('\n');
    ready.append("Press ENTER to stop.\n");
    return ready.toString();
  }

  /**
   * Reports non-daemon threads (typically started by the web application and not stopped with it)
   * that keep the JVM, and so the Gradle task, running after the server has stopped.
   */
  private static void reportLingeringThreads(ClassLoader webappLoader) throws InterruptedException {
    List<Thread> lingering = LingeringThreads.find(LINGERING_THREADS_GRACE);
    if (lingering.isEmpty()) return;
    Console.warn(LingeringThreads.describe(lingering, webappLoader));
  }

  /**
   * Stops the server (once) and checks that its ports have been released, warning otherwise.
   */
  private static void stop(Server server, Map<Integer, String> ports, AtomicBoolean stopped) {
    if (!stopped.compareAndSet(false, true)) return;
    try {
      server.stop();
    } catch (Exception ex) {
      Console.warn("Error while stopping the Berlioz dev server: " + ex);
    }
    List<String> held = new ArrayList<>();
    for (Map.Entry<Integer, String> port : ports.entrySet()) {
      if (!Ports.isFree(port.getKey())) {
        List<String> owners = Ports.owners(port.getKey());
        held.add(port.getKey() + " (" + port.getValue() + ")"
            + (owners.isEmpty() ? "" : " held by " + String.join(", ", owners)));
      }
    }
    if (!held.isEmpty()) {
      Console.warn("Port(s) still in use after stopping the Berlioz dev server: " + String.join("; ", held));
    }
  }

  private static void stopQuietly(Server server) {
    try {
      server.stop();
    } catch (Exception ignored) {
      // Already failing to start
    }
  }

  private static BindException findBindException(Throwable ex) {
    for (Throwable t = ex; t != null; t = t.getCause()) {
      if (t instanceof BindException bind) return bind;
      for (Throwable suppressed : t.getSuppressed()) {
        BindException bind = findBindException(suppressed);
        if (bind != null) return bind;
      }
    }
    return null;
  }

  /**
   * Stops the server when a line is entered on the console; end of input is ignored so that the
   * server keeps running when there is no interactive console.
   */
  private static Thread startConsoleListener(Server server, Map<Integer, String> ports, AtomicBoolean stopped) {
    Thread listener = new Thread(() -> {
      try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
        // Any line stops the server
        String line = in.readLine();
        if (line != null) {
          Console.print(Console.detail("Stopping Berlioz dev server..."));
          stop(server, ports, stopped);
        }
      } catch (Exception ex) {
        // Unable to read the console: rely on interrupt to stop
      }
    }, "berlioz-dev-console");
    listener.setDaemon(true);
    listener.start();
    return listener;
  }

  /**
   * Creates a PKCS12 keystore with a self-signed certificate for the host name and localhost
   * using the keytool of the running JVM, unless it already exists. A keystore created by this
   * launcher for another host name is replaced; any other keystore is left as is.
   */
  private static void ensureKeystore(Path keystore, String password, String hostname)
      throws IOException, InterruptedException {
    if (Files.exists(keystore)) {
      if (!isOwnCertificateForOtherHost(keystore, password, hostname)) return;
      Console.print(Console.detail("Replacing self-signed certificate in " + keystore + " to cover " + hostname));
      Files.delete(keystore);
    }
    Path parent = keystore.getParent();
    if (parent != null) Files.createDirectories(parent);
    String exe = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("windows") ? "keytool.exe" : "keytool";
    Path keytool = Path.of(System.getProperty("java.home"), "bin", exe);
    String san = "dns:" + LOCALHOST + (LOCALHOST.equalsIgnoreCase(hostname) ? "" : ",dns:" + hostname);
    List<String> command = List.of(keytool.toString(), "-genkeypair",
        "-alias", KEY_ALIAS,
        "-keyalg", "RSA", "-keysize", "2048", "-validity", "3650",
        "-dname", "CN=" + hostname,
        "-ext", "SAN=" + san + ",ip:127.0.0.1,ip:0:0:0:0:0:0:0:1",
        "-storetype", KEYSTORE_TYPE,
        "-keystore", keystore.toString(),
        "-storepass", password, "-keypass", password);
    Process process = new ProcessBuilder(command).inheritIO().start();
    if (process.waitFor() != 0) {
      throw new IOException("Unable to create the development keystore " + keystore + " with " + keytool);
    }
    Console.print(Console.detail("Created self-signed certificate for " + hostname + " in " + keystore));
  }

  /**
   * Whether the keystore holds a certificate created by this launcher (under its alias, with its
   * password) that does not list the host name: such a certificate must be created again.
   */
  private static boolean isOwnCertificateForOtherHost(Path keystore, String password, String hostname) {
    try (var in = Files.newInputStream(keystore)) {
      KeyStore store = KeyStore.getInstance(KEYSTORE_TYPE);
      store.load(in, password.toCharArray());
      Certificate certificate = store.getCertificate(KEY_ALIAS);
      if (!(certificate instanceof X509Certificate x509)) return false;
      Collection<List<?>> names = x509.getSubjectAlternativeNames();
      if (names != null) {
        for (List<?> name : names) {
          // Type 2 is a DNS name
          if (Integer.valueOf(2).equals(name.get(0)) && hostname.equalsIgnoreCase(String.valueOf(name.get(1)))) {
            return false;
          }
        }
      }
      return true;
    } catch (Exception ex) {
      // Not a keystore created by this launcher: leave it alone
      return false;
    }
  }

  /** Converts classpath entries to Jetty's comma-separated extra classpath (skipping missing entries). */
  private static String toExtraClasspath(List<String> classpath) {
    List<String> entries = new ArrayList<>();
    for (String entry : classpath) {
      if (!entry.isBlank() && new File(entry).exists()) entries.add(entry);
    }
    return String.join(",", entries);
  }

  /** Whether to color the console output: {@code always} or {@code never} (the default when absent). */
  static boolean parseColor(String value) {
    if (value == null || value.equals("never")) return false;
    if (value.equals("always")) return true;
    throw new InvalidOptionException("Expected --color=always or --color=never but got: --color=" + value);
  }

  private static Map<String, String> toTokens(List<String> pairs) {
    Map<String, String> tokens = new LinkedHashMap<>();
    for (String pair : pairs) {
      int eq = pair.indexOf('=');
      if (eq <= 0) throw new InvalidOptionException("Expected --token=NAME=value but got: --token=" + pair);
      tokens.put(pair.substring(0, eq), pair.substring(eq + 1));
    }
    return tokens;
  }

  /**
   * The {@code --name=value} options; when an option is repeated, its last value is used unless
   * all of them are asked for.
   */
  private static final class Options {

    private final Map<String, List<String>> values;

    private Options(Map<String, List<String>> values) {
      this.values = values;
    }

    static Options parse(String[] args) {
      Map<String, List<String>> values = new HashMap<>();
      for (String arg : args) {
        int eq = arg.indexOf('=');
        if (!arg.startsWith("--") || eq < 0) {
          throw new InvalidOptionException("Expected an argument of the form --name=value but got: " + arg);
        }
        values.computeIfAbsent(arg.substring(2, eq), k -> new ArrayList<>()).add(arg.substring(eq + 1));
      }
      return new Options(values);
    }

    /** {@return whether the option is given, even with a blank value} */
    boolean contains(String name) {
      return values.containsKey(name);
    }

    /** {@return the option's last value, or {@code null} when not given} */
    String get(String name) {
      List<String> all = values.get(name);
      return all == null ? null : all.get(all.size() - 1);
    }

    /** {@return the option's last value, or the default value when not given} */
    String getOrDefault(String name, String defaultValue) {
      String value = get(name);
      return value == null ? defaultValue : value;
    }

    /** {@return the option's last value, or {@code null} when not given or blank} */
    String value(String name) {
      String value = get(name);
      return value == null || value.isBlank() ? null : value;
    }

    /** {@return all the values of a repeatable option, in order} */
    List<String> all(String name) {
      return values.getOrDefault(name, List.of());
    }

    String required(String name) {
      String value = value(name);
      if (value == null) throw new InvalidOptionException("Missing required argument --" + name + "=...");
      return value;
    }

    /** {@return the option's last value as a port number, or the default value when not given or blank} */
    Integer port(String name, Integer defaultValue) {
      String value = value(name);
      if (value == null) return defaultValue;
      try {
        return Integer.valueOf(value.trim());
      } catch (NumberFormatException ex) {
        throw new InvalidOptionException("Expected a port number but got: --" + name + "=" + value);
      }
    }
  }

  /**
   * An invalid option of the launcher, reported by its message alone: unlike an
   * {@link IllegalArgumentException} from Jetty or the web application, its stack trace says nothing.
   */
  static final class InvalidOptionException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    InvalidOptionException(String message) {
      super(message);
    }
  }

}
