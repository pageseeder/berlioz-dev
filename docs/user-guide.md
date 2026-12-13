# Berlioz dev server: user guide

The `org.pageseeder.berlioz-dev` Gradle plugin runs a Berlioz web application locally on embedded
Jetty 12 (EE8, `javax.servlet`). It replaces Gretty: run `./gradlew appRun`, open the printed URL,
and edit XSLT, configuration and static files while the server runs.

- [Requirements](#requirements)
- [Setting up an app](#setting-up-an-app)
- [Running the server](#running-the-server)
- [Configuration](#configuration)
- [Jetty modules and production differences](#jetty-modules-and-production-differences)
- [Tokens and filtered files](#tokens-and-filtered-files)
- [HTTPS and host names](#https-and-host-names)
- [Environment variables and `.env` files](#environment-variables-and-env-files)
- [Debugging](#debugging)
- [Migrating from Gretty](#migrating-from-gretty)
- [Troubleshooting](#troubleshooting)

## Requirements

- **Gradle 8.5 or later.** The plugin fails with a clear message on older versions; upgrade the
  wrapper with `./gradlew wrapper --gradle-version=8.5` (or later).
- **Java 17 or later** for the Gradle JVM. The server itself runs on the app's Java toolchain
  (`java { toolchain { ... } }`), or on Gradle's JVM if none is set.
- Access to the Gradle Plugin Portal and Maven Central, where the plugin and its launcher are
  published.

## Setting up an app

### 1. Repositories

The plugin is resolved from the Gradle Plugin Portal, Gradle's default for plugins: there is nothing
to declare, unless `pluginManagement { repositories { ... } }` lists other repositories, in which
case add `gradlePluginPortal()` to them. The launcher (`berlioz-dev-server`) is resolved from Maven
Central, like the app's own dependencies, so it must be in the project's repositories. In
`build.gradle.kts`:

```kotlin
repositories {
  mavenCentral()
}
```

(or in `dependencyResolutionManagement { repositories { ... } }` in `settings.gradle.kts`, if that is
where the app declares them).

### 2. Apply the plugin

In `build.gradle.kts`:

```kotlin
plugins {
  id("org.pageseeder.berlioz-dev") version "0.7.0"
}
```

or, with a version catalog (`gradle/libs.versions.toml`):

```toml
[versions]
berlioz-dev = "0.7.0"

[plugins]
berlioz-dev = { id = "org.pageseeder.berlioz-dev", version.ref = "berlioz-dev" }
```

```kotlin
plugins {
  alias(libs.plugins.berlioz.dev)
}
```

The plugin applies the `war` plugin, so you don't need to apply it yourself. Declare the servlet API
as `providedRuntime` (or `providedCompile`) as usual: Jetty provides it, and it is left out of the
webapp classpath.

If the app uses dependency verification, regenerate it after adding or upgrading the plugin:

```shell
./gradlew --write-verification-metadata sha256 help
```

### 3. Configure (optional)

With no configuration, the app is served from `src/main/webapp` at `http://localhost:8080/` and
`https://localhost:8443/`. A typical configuration:

```kotlin
berliozDev {
  hostname = "myapp.localhost"
  httpPort = 8999
  mode = "local"
  appdata = layout.projectDirectory.dir("local/appdata")
  keystore = layout.projectDirectory.file("local/dev-keystore.p12")
  env = layout.projectDirectory.file("local/.env")
}
```

Settings are assigned with `=`, as above (`httpPort.set(8999)` is the same).
Collections are added to with `.add(...)` or `.addAll(...)`; `=` replaces them.

## Running the server

| Task | What it does |
|---|---|
| `./gradlew appRun` | Builds the classes and starts the server |
| `./gradlew appRunDebug` | Same, with a debugger listening on `debugPort` (default 5005) |
| `./gradlew appRunWar` | Builds the WAR and runs it as packaged (see [Running the WAR](#running-the-war)) |

They are in the `berlioz` task group (`./gradlew tasks --group berlioz`). Once started, the server
prints its URLs:

```
Berlioz dev server started:
  http://myapp.localhost:8999/
  https://myapp.localhost:8443/  (self-signed certificate)
Libraries: 30 in /path/to/myapp/build/berlioz-dev/appRun-lib/WEB-INF/lib
Jetty logs: /path/to/myapp/build/berlioz-dev/jetty.log (warnings and errors shown here too)
Press ENTER to stop.
```

**Press ENTER to stop** (Ctrl+C also works). The ports are checked after it stops, and a warning is
printed if one is still held.

Once stopped with ENTER, the server waits up to two seconds for non-daemon threads to finish (it
exits as soon as they do), then lists any still running, usually started by the web application and
not stopped with it (an executor that is never shut down, or a cache still writing data). These
threads keep the JVM, and so the Gradle task, running; the server does not terminate them:

```
[WARNING] Non-daemon thread(s) still running after the Berlioz dev server stopped, which keep the JVM, and so the Gradle task, running:
  "accounts.data" (started by the web application): idle executor thread (waiting for tasks)
The task ends once these threads finish. Idle executor workers may stay alive until their executor is shut down or an idle timeout expires. Press Ctrl+C or stop the Gradle task to end it now.
They should be stopped with the web application (e.g. in ServletContextListener.contextDestroyed).
```

Whether to wait or to stop is up to you: the task ends when the last non-daemon thread finishes.
An idle executor worker may finish after its configured timeout, or stay alive waiting for tasks.
To stop now, press Ctrl+C or use the IDE's *Stop* button.
Either way, the listed threads usually point to a shutdown the application is missing.

On a server the JVM is usually killed, so these threads go unnoticed, but they also prevent the
web application from being stopped or redeployed cleanly.

### What reloads without a restart

- **XSLT, configuration and static files** under the webapp directory: changes apply immediately.
  When tokens are replaced (the default), the server serves a copy in `build/berlioz-dev/webapp`
  that is synchronised with the source every 500 ms, so allow half a second.
- **Java classes and dependencies**: restart the server (`appRun` rebuilds them first).
- **`.env` file and `berliozDev { ... }` settings**: restart the server.

### Libraries (`WEB-INF/lib`)

The jars of the webapp classpath are laid out in `build/berlioz-dev/appRun-lib/WEB-INF/lib`
(`appRunDebug-lib` for `appRunDebug`), emptied at each start, and Jetty combines that directory with
the webapp directory. The application sees them in `WEB-INF/lib`, as in the WAR: bzadmin lists them,
for example. Compiled classes are added to the class loader directly. If the directory cannot be
emptied (on Windows, a jar may still be open in another process), a new one is used in
`appRun-lib-fallback`, emptied at a later start.

The launcher warns about what would make the application differ from the WAR, or depend on chance,
and says what to do:

- a jar with the same file name (ignoring case) as another one, or as a jar in the webapp's own
  `WEB-INF/lib`: the WAR can hold only one of them, so the second one is left out;
- jars with classes in common: which copy is used depends on the order Jetty loads the jars in (by
  file name, here as in production). Exclude one of the dependencies unless they are meant to overlap.

### Staying logged in across restarts

Sessions are lost when the server stops, so a restart after a Java change logs you out. To keep
them, turn on persistent sessions (off by default):

```kotlin
berliozDev {
  persistentSessions = true
}
```

Sessions are then saved in `build/berlioz-dev/sessions` when they change and when the server stops,
and restored when it starts again.

- **Attributes must be serializable.** Jetty warns about those that are not
  (`NotSerializableException` names the class) and keeps the session in memory only, so it works
  until the next restart.
- **Changed classes.** A session that can no longer be read, typically because the class of an
  attribute has changed since it was saved, is deleted: that request gets a new session (you are
  logged out once).
- **The files hold credentials.** Session IDs and attributes are saved as is, so the directory is
  private to your user (`rwx------` where the file system supports it, not on Windows). It is in
  `build/`, so it is not committed and `clean` removes it: run `./gradlew clean` to log everyone out.
- **Problems don't stop the server.** If the directory cannot be used (for example, it belongs to
  another user), the server warns and keeps sessions in memory only.

This is a local convenience, independent of how production manages sessions: `jettyConfig` only
notes it. If the production image itself saves sessions in files, add the `session-store-file`
module instead (see [Jetty modules](#jetty-modules-and-production-differences)); it has the same effect.

### Running the WAR

`./gradlew appRunWar` builds the WAR (`build/libs/*.war`) and serves it as packaged, with the same
settings as `appRun` (ports, HTTPS, `.env`, JVM arguments, Jetty modules). Use it to check the
packaged application before building the Docker image: the files actually in the WAR, the
`providedRuntime` exclusions, the libraries in `WEB-INF/lib` and the replaced tokens.

Jetty extracts the WAR into `build/berlioz-dev/appRunWar/webapp`, emptied at each start. Nothing is
reloaded while it runs: to apply a change, stop the server and run `appRunWar` again (it rebuilds the
WAR first). For day-to-day development, use `appRun`.

There is no `appRunWarDebug` task: use the IDE's *Debug* action on `appRunWar`, or
`./gradlew appRunWar --debug-jvm`, which waits for a debugger to attach on port 5005.

### Running from an IDE

In IntelliJ IDEA, run the `appRun` task from the Gradle tool window (Tasks › berlioz). To debug,
run `appRunDebug` and attach a *Remote JVM Debug* configuration to `localhost:5005`, or simply
start `appRun` with the IDE's *Debug* action.

Stopping with ENTER needs a console that forwards input. If yours doesn't, use the IDE's *Stop*
button: the server stops on interrupt as well.

The *Stop* button cancels the Gradle build, so IntelliJ reports it as a failure:

```
> Task :appRun FAILED
...
> Build cancelled while executing task ':appRun'
```

This is expected: Gradle reports any cancelled task this way. The server still shuts down cleanly
(Jetty and the web application are stopped and the ports released), but its shutdown messages,
such as `[BERLIOZ_STOP]`, and the port check after it stops are not shown: Gradle stops displaying
the task's output once the build is cancelled. Jetty's own messages are still written to
`build/berlioz-dev/jetty.log`, and the next `appRun` checks the ports before starting.

## Configuration

All settings are in the `berliozDev { ... }` extension.

| Property | Default | Description |
|---|---|---|
| `hostname` | `localhost` | Host name of the printed URLs and the self-signed certificate (see [HTTPS](#https-and-host-names)) |
| `httpPort` | `8080` | HTTP port |
| `httpsEnabled` | `true` | Whether to also listen on HTTPS |
| `httpsPort` | `8443` | HTTPS port |
| `debugPort` | `5005` | Debugger (JDWP) port used by `appRunDebug` |
| `contextPath` | `/` | Context path of the web application |
| `mode` | none | Berlioz mode, passed as `-Dberlioz.mode` (e.g. `local`, `dev`) |
| `appdata` | none | Berlioz application data directory, passed as `-Dberlioz.appdata` |
| `console` | `normal` | How much Berlioz reports at startup and shutdown: `quiet`, `normal`, `verbose` or `legacy`, passed as `-Dberlioz.console` (see [Berlioz startup report](#berlioz-startup-report)) |
| `webappDirectory` | `src/main/webapp` | Web application source directory |
| `tokens` | `APP_VERSION`, `APP_DATE` | Tokens replaced in the filtered files (see [Tokens](#tokens-and-filtered-files)) |
| `filteredFiles` | `WEB-INF/config/config.xml` | Ant-style patterns of the files in which tokens are replaced |
| `keystore` | `build/berlioz-dev/keystore.p12` | PKCS12 keystore for HTTPS, created if missing |
| `env` | none | `.env` file loaded into the server's environment |
| `requiredEnv` | none | Environment variables to warn about when missing |
| `jvmArgs` | none | Additional JVM arguments for the server |
| `webInfIncludeJarPattern` | Jetty's default | Regex of the jars scanned for `web-fragment.xml`, `META-INF/resources` and servlet annotations (`@WebServlet`...) |
| `jettyLog` | `build/berlioz-dev/jetty.log` | File the Jetty logs are written to, emptied at each start; warnings and errors also go to the console (see [Logs](#logs)) |
| `jettyVersion` | the launcher's (12.0.41) | Overrides the Jetty 12 version |
| `jettyModules` | none | Optional Jetty modules, named as in `start.jar --add-modules` (see [Jetty modules](#jetty-modules-and-production-differences)) |
| `persistentSessions` | `false` | Keeps sessions across restarts in `build/berlioz-dev/sessions` (see [Staying logged in](#staying-logged-in-across-restarts)) |
| `dockerfile` | `Dockerfile` | Dockerfile compared with the local configuration by `jettyConfig` |
| `color` | `auto` | Colors in the console: `auto`, `always` or `never`, passed to the server as `-Dberlioz.color` (see [Colors](#colors-in-the-console)) |

### Examples

Extra JVM arguments and system properties:

```kotlin
berliozDev {
  jvmArgs.addAll("-Xmx2g", "--enable-native-access=ALL-UNNAMED", "-Dmy.property=value")
}
```

Serving resources from library jars (`META-INF/resources`) or web fragments, only scanning the jars
that need it (faster startup):

```kotlin
berliozDev {
  webInfIncludeJarPattern = ".*/(pso-berlioz-kickstart|pso-bzadmin)-[^/]*\\.jar$"
}
```

HTTP only:

```kotlin
berliozDev {
  httpsEnabled = false
}
```

Matching the Jetty version of a Docker image:

```kotlin
berliozDev {
  jettyVersion = "12.0.41"
}
```

Extra jars for the server itself (not the web application) can be added to the `berliozDevServer`
configuration; the launcher is always included, so there is no need to declare it.

## Jetty modules and production differences

In production, Jetty is set up by the Dockerfile, usually with `start.jar --add-modules=...` and
`jetty.*` properties. Locally, the server always has the equivalent of `server`, `http`,
`ee8-deploy` and `ee8-webapp` (plus `ssl` and `https` unless `httpsEnabled` is false). The other
modules that change what the web application sees are optional, as in production:

| Module | Effect |
|---|---|
| `ee8-annotations` | Servlets, filters and listeners declared with `@WebServlet`, `@WebFilter` and `@WebListener` are registered (without it they are ignored: 404) |
| `forwarded` | The `Forwarded` and `X-Forwarded-*` headers of a proxy set the request scheme, host and client address (`http-forwarded` is accepted too) |
| `requestlog` | Requests are logged to `build/berlioz-dev/request.log`, emptied at each start |
| `session-store-file` | Sessions are saved in `build/berlioz-dev/sessions`: you stay logged in across restarts, and session attributes that cannot be serialized show up locally (to keep sessions only locally, use `persistentSessions` instead) |

```kotlin
berliozDev {
  jettyModules.addAll("ee8-annotations", "forwarded", "session-store-file")
}
```

The modules always enabled locally and `console-capture` are accepted too, so the list of the
Dockerfile can be copied as is. Other modules fail the build with the list of supported ones.

### Comparing with the Dockerfile

`./gradlew jettyConfig` prints the local configuration as `start.jar` options and compares it with
the `Dockerfile` of the project (or `berliozDev.dockerfile`): the version of the `jetty` image, the
modules and the `jetty.*` properties.

```
Local Jetty configuration (appRun), as start.jar options:
  Jetty 12.0.41
  --add-modules=server,http,ssl,https,ee8-deploy,ee8-webapp,ee8-annotations
  jetty.httpConfig.sendServerVersion=false

Compared with Dockerfile:
  = Jetty 12.0.41
  ! ee8-annotations: local only, add it to the Dockerfile or remove it from berliozDev.jettyModules [@WebServlet, @WebFilter and @WebListener]
  ! forwarded: Dockerfile only, add it to berliozDev.jettyModules [Forwarded/X-Forwarded-* headers set the request scheme, host and client address]
  - requestlog: Dockerfile only, add it to berliozDev.jettyModules [request log]
  - ssl, https: local only (berliozDev.httpsEnabled); in production, HTTPS is usually handled by a proxy, see the forwarded module
  ! jetty.deploy.webInfScanJarPattern: local unset (Jetty's default), Dockerfile .*/pso-berlioz-kickstart-[^/]*\.jar$: set berliozDev.webInfIncludeJarPattern
  = jetty.httpConfig.sendServerVersion
  - jetty.requestlog.timezone: logging only, not compared

3 differences (!) that may change the behaviour of the web application.
```

`=` is the same, `!` may change the behaviour of the web application, `-` is a known difference
without effect on it. The Dockerfile is read as the shell would run it (line continuations, quotes,
backslashes, `ENV` and `ARG` variables), so an unquoted `\.jar\$` is reported as `.jar$`. Only the
`start.jar` options are compared: environment variables, JVM options and the files the image adds
to `$JETTY_BASE` are not.

### Default servlet and JSP

Jetty applies its default descriptor (`webdefault-ee8.xml`) to every web application, both locally
and in the Docker image. Where Berlioz recommends otherwise, the web application should override it
itself, so that it behaves the same everywhere; the server warns at startup when it does not:

| Setting | Jetty's default | Recommended |
|---|---|---|
| `dirAllowed` | `true`: directories without a welcome file are listed | `false` |
| `welcomeServlets` | `false`: a welcome file served by a servlet (e.g. `home.html`) is not found | `true` |
| `*.jsp`, `*.jspf`, `*.jspx`, `*.xsp` (and upper case) | Jetty's JSP servlet, which responds 500 without JSP support | 404 |

Berlioz Kickstart's web fragment sets `dirAllowed` and `welcomeServlets` and, since Berlioz
0.14.8, maps the JSP extensions to a servlet that responds 404. Otherwise, add them to
`WEB-INF/web.xml`.

For the JSP extensions, map them to a servlet that always responds 404. Do not map them to the
`default` servlet: it would serve the source of such a file (the server warns about it too). Jetty's
own 404 servlet cannot be used, since Jetty hides its classes from the web application. Since
Berlioz 0.14.8, use `org.pageseeder.berlioz.servlet.NotFoundServlet`; with an older version, add a
minimal one to the application:

```java
public final class NotFoundServlet extends HttpServlet {
  @Override
  protected void service(HttpServletRequest req, HttpServletResponse res) throws IOException {
    res.sendError(HttpServletResponse.SC_NOT_FOUND);
  }
}
```

and declare it in `WEB-INF/web.xml` with the context parameters (with your own servlet, use its
class's full name instead of Berlioz's):

```xml
<context-param>
  <param-name>org.eclipse.jetty.servlet.Default.dirAllowed</param-name>
  <param-value>false</param-value>
</context-param>
<context-param>
  <param-name>org.eclipse.jetty.servlet.Default.welcomeServlets</param-name>
  <param-value>true</param-value>
</context-param>
<!-- Replaces the mappings of Jetty's JSP servlet: always 404 -->
<servlet>
  <servlet-name>not-found</servlet-name>
  <servlet-class>org.pageseeder.berlioz.servlet.NotFoundServlet</servlet-class>
</servlet>
<servlet-mapping>
  <servlet-name>not-found</servlet-name>
  <url-pattern>*.jsp</url-pattern>
  <url-pattern>*.jspf</url-pattern>
  <url-pattern>*.jspx</url-pattern>
  <url-pattern>*.xsp</url-pattern>
  <url-pattern>*.JSP</url-pattern>
  <url-pattern>*.JSPF</url-pattern>
  <url-pattern>*.JSPX</url-pattern>
  <url-pattern>*.XSP</url-pattern>
</servlet-mapping>
```

## Logs

Jetty's own logs (startup, deployment, request errors it handles) are written to
`build/berlioz-dev/jetty.log`, emptied each time the server starts, so the console mostly shows the
output of the web application (its own Logback or other SLF4J binding is not affected). Jetty's
warnings and errors, such as an uncaught exception from a request or a deployment problem, are
still printed on the console too, with their stack traces. The path is
printed with the URLs at startup; follow it with `tail -f build/berlioz-dev/jetty.log`.

Another file, or back to the console:

```kotlin
berliozDev {
  jettyLog = layout.projectDirectory.file("logs/jetty.log")
  // jettyLog.convention(null as RegularFile?)  // console (= null falls back to the default)
}
```

### Berlioz startup report

Berlioz 0.14.8 and later report startup and shutdown at the level set with `berliozDev.console`,
passed as `-Dberlioz.console` (older versions ignore it):

| Level | Shows |
|---|---|
| `quiet` | One summary line, then every warning and error |
| `normal` (default) | One status line per section, warnings and errors |
| `verbose` | Also the files looked at, where each setting came from and stack traces |
| `legacy` | The format of Berlioz 0.14.7 (deprecated, removed in Berlioz 1.0) |

```kotlin
berliozDev {
  console = "verbose"
}
```

Warnings and errors are shown at every level. Since the plugin always sets the system property, it
takes precedence over a `BERLIOZ_CONSOLE` environment variable (in a `.env` file, for example): use
this setting instead. A `berlioz.console` parameter in `web.xml` still wins over both.

## Colors in the console

The run tasks color their console output so that the important lines stand out: the "started"
block, warnings, errors and Jetty's warnings. Without colors, IntelliJ shows everything the server
prints on standard error in red and the rest in white, and a terminal shows both alike.

The server cannot tell on its own whether a person is watching: its output is a pipe to Gradle.
The plugin decides, with `berliozDev.color`:

- `always` or `never`: as set, whatever the rules below say.
- `auto` (default), checking in order:
  1. the `NO_COLOR` environment variable is set and not empty ([no-color.org](https://no-color.org)): no colors;
  2. `TERM` is `dumb`: no colors;
  3. Gradle's console is plain (`--console=plain`): no colors; otherwise (`rich`, `verbose`, `auto`): colors.

Gradle cannot tell whether its client is attached to a terminal, so `auto` assumes it is. When the
output goes to a file or to CI, turn colors off with any of:

```shell
./gradlew appRun --console=plain
NO_COLOR=1 ./gradlew appRun
```

```kotlin
berliozDev {
  color = "never"
}
```

The decision is passed to the launcher (`--color=always|never`) and to the web application as the
`berlioz.color` system property (`always` or `never`), set before `jvmArgs`, which can override it.
The colors are Berlioz's, so the whole console reads as one system: the basic ANSI colors, which
terminal themes can adjust, bright green, and lavender (256-color `38;5;147`) for names and values,
such as a variable, setting, Jetty module or thread name (paths stay plain). Each line is reset at
its end:

| Role | Style | berlioz-dev (plugin and launcher) | Berlioz startup report | Logback |
|---|---|---|---|---|
| success | bright green | "Berlioz dev server started:" | `OK` (`✓`) sections, `Done!` | – |
| link | bold | URLs printed at startup | – | – |
| warning | yellow | `[WARNING] …`, Jetty `WARN` lines | `WARN` (`!`) sections | `%highlight`: red |
| error | red | failure to start, Jetty `ERROR` lines | `FAIL` (`✗`) sections | `%highlight`: bold red |
| code | lavender | names in messages, e.g. the variables loaded from `.env`, Jetty modules | names and values | – |
| detail | bright black (gray) | `Synced …`, `Libraries:`, `Jetty logs:`, "Berlioz dev server stopped; …" | `[BERLIOZ_INIT]`/`[BERLIOZ_STOP]` prefix | `%gray(%logger)` |
| info | default (Berlioz: bright cyan) | other lines | `INFO` (`i`) sections | `%highlight`: INFO blue |

Berlioz also shows its `Starting Berlioz` and `Stopping Berlioz` titles in bold pink (256-color).

The Jetty log file never contains escape codes: only the copy of its warnings and errors on the
console is colored. Logback's `%highlight` shows warnings in red rather than yellow; matching the
launcher would take a custom converter.

Berlioz prints its start and stop banner in color in versions that read `berlioz.color`; others
ignore it. The app's logging only uses colors if its configuration says so. With mode `local`,
Berlioz loads `WEB-INF/config/logback-local.xml`, which can choose its pattern from the property
through logback's nested variable substitution (no Janino or `<if>` needed):

```xml
<property name="PATTERN_always" value="%highlight(%-5level) %gray(%logger{30}) - %msg%n"/>
<property name="PATTERN_never"  value="%-5level %logger{30} - %msg%n"/>

<appender name="STDOUT" class="ch.qos.logback.core.ConsoleAppender">
  <encoder>
    <pattern>${PATTERN_${berlioz.color:-never}}</pattern>
  </encoder>
</appender>
```

When the property is missing (the WAR in production, tests), the pattern is the plain one. Keep the
default configurations (`logback.xml`, `logback-default.xml`) without colors, since they serve
production.

## Tokens and filtered files

`@NAME@` tokens in the filtered files are replaced, **both in the WAR** built by `./gradlew war` and
in the web application run by `appRun`. By default:

| Token | Value |
|---|---|
| `@APP_VERSION@` | The project version (`version` in `build.gradle.kts` or `gradle.properties`) |
| `@APP_DATE@` | Today's date, e.g. `2026-11-23` |

in `WEB-INF/config/config.xml`. For example:

```xml
<application version="@APP_VERSION@" date="@APP_DATE@"/>
```

Add tokens or files:

```kotlin
berliozDev {
  tokens.put("BUILD_ENV", "local")
  filteredFiles.add("WEB-INF/config/*.xml")
}
```

Replace the defaults entirely with `tokens = mapOf(...)` / `filteredFiles = listOf(...)`.

When there are tokens to replace, `appRun` serves the synchronised copy in `build/berlioz-dev/webapp`
rather than `src/main/webapp`. Always edit the source: changes made to the copy are overwritten.
To serve `src/main/webapp` directly, turn replacement off with `tokens.empty()` (this also turns it
off in the WAR).

## HTTPS and host names

HTTPS is enabled by default with a self-signed certificate, created on the first run in the
`keystore` file for the `hostname` and `localhost`. Your browser will warn about it the first time:
accept it once.

- **Keep the keystore outside `build/`** (e.g. `local/dev-keystore.p12`, ignored by Git), otherwise
  `./gradlew clean` deletes it and you have to accept a new certificate.
- If you change `hostname`, the certificate is created again for the new name.
- Browsers resolve any `*.localhost` name (e.g. `myapp.localhost`) to your machine, so no hosts file
  entry is needed. Other names need one in `/etc/hosts`.
- The server listens on all interfaces, so it can also be reached from another device on your network
  by IP address (the certificate will not match, but the server accepts the request).

Using distinct host names per app keeps their cookies separate when several apps run at once.

## Environment variables and `.env` files

Secrets and machine-specific settings (e.g. used by `${NAME}` placeholders in the Berlioz
configuration) can be kept out of the build script in a `.env` file:

```kotlin
berliozDev {
  env = layout.projectDirectory.file("local/.env")
  requiredEnv.addAll("DEV_OAUTH_CLIENT", "DEV_OAUTH_SECRET")
}
```

```shell
# local/.env (do not commit it: commit a local/.env.example instead)
DEV_OAUTH_CLIENT=my-client-id
DEV_OAUTH_SECRET='s3cr3t#with-hash'
export API_URL="https://api.example.com"   # comment
```

- Supported syntax: `NAME=value`, optional `export`, `#` comments, single-quoted (literal) and
  double-quoted values (with `\n`, `\t`, `\"`, `\\` escapes). Multi-line values and `${VAR}`
  expansion are not supported.
- **Variables already set in your environment win** over the file, so you can override one for a
  single run: `DEV_OAUTH_SECRET=other ./gradlew appRun`.
- Blank values are ignored.
- The file is read each time the server starts; a missing file is not an error.
- Variables listed in `requiredEnv` that are not set produce a warning, not a failure.

The names of the loaded variables are printed at startup; their values never are.

## Debugging

```shell
./gradlew appRunDebug
```

starts the server with a debugger listening on `debugPort` (default 5005), without waiting for a
debugger to attach. Attach your IDE's remote debugger to `localhost:5005`. If several apps are
debugged at once, give each one its own `debugPort`.

## Migrating from Gretty

1. Remove the Gretty plugin and the `gretty { ... }` block.
2. Apply `org.pageseeder.berlioz-dev` (see [Setting up an app](#setting-up-an-app)).
3. Move the settings to `berliozDev { ... }`:

   | Gretty | berlioz-dev |
   |---|---|
   | `httpPort`, `httpsPort`, `httpsEnabled` | same names |
   | `contextPath` | `contextPath` |
   | `debugPort` | `debugPort` |
   | `jvmArgs` | `jvmArgs` |
   | `systemProperty "berlioz.mode", ...` | `mode` |
   | `systemProperty "berlioz.appdata", ...` | `appdata` |
   | custom `filter` / token replacement in config | `tokens` and `filteredFiles` |

4. Remove any custom task that replaced `@APP_VERSION@` / `@APP_DATE@`: the plugin does it in the WAR
   and locally.
5. Run `./gradlew appRun` (the task names are unchanged). Gretty's `appRunWar` is also available;
   the other Gretty tasks (`appRunWarDebug`, `appStart`, `appStop`, ...) are not.

## Troubleshooting

**"Port(s) already in use"**: the task checks the ports before starting and names the process
holding each one, e.g. a server from a previous run still alive. Stop it (`kill <pid>`) or change
the port in `berliozDev { ... }`.

**"The org.pageseeder.berlioz-dev plugin requires Gradle 8.5 or later"**: upgrade the Gradle wrapper.

**Cannot resolve `org.pageseeder.berlioz:berlioz-dev-server`**: the project's own repositories
(not only `pluginManagement`) must include Maven Central, and the server must be published there at
the same version as the plugin.

**Dependency verification failed after an upgrade**: run
`./gradlew --write-verification-metadata sha256 help` and commit `gradle/verification-metadata.xml`.

**My change in `src/main/webapp` doesn't appear**: wait half a second for the sync, and check that you
edited the source, not `build/berlioz-dev/webapp`. Java changes need a restart.

**The browser warns about the certificate on every run**: the keystore is in `build/` and is deleted by
`clean`; move it with `keystore = layout.projectDirectory.file("local/dev-keystore.p12")`.

**`appRun` keeps running after ENTER, or warns about threads still running**: the web application
has non-daemon threads still active (see *Running the server*). Wait for them to finish, or stop the
task with Ctrl+C. Idle executor workers may remain alive until their executor is shut down or an
idle timeout expires; stop them when the web application is destroyed in a
`ServletContextListener.contextDestroyed()`.

**"Libraries left out of WEB-INF/lib" or "Libraries with classes in common"**: two jars clash, so
the application may behave differently from the WAR or after an upgrade (see
[Libraries](#libraries-web-inflib)). Exclude one of the dependencies, or remove the jar from the
webapp directory.

**"Unable to save sessions"**: the session directory cannot be used (for example, it belongs to
another user), so sessions are only kept until the server stops. Delete `build/berlioz-dev/sessions`
or check its permissions.

**ENTER doesn't stop the server**: the console doesn't forward input (some IDE run windows); use Ctrl+C
or the IDE's *Stop* button.
