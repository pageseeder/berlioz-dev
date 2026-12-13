# Changelog

All notable changes to the `org.pageseeder.berlioz-dev` plugin and the `berlioz-dev-server` launcher,
which are always released together with the same version.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project
adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.7.0] - 2026-12-13

### Added

- Colors in the console, the same as Berlioz's: the launcher prints the "started" block in green
  with the URLs in bold, details in gray, warnings (its own, the plugin's and Jetty's, with or
  without a Jetty log file) in yellow and errors in red, so that they stand out in a terminal and in
  IntelliJ, where they no longer all look like stderr's red. Names, such as the variables loaded from
  the `.env` file or the Jetty modules, are in lavender, as in Berlioz's startup report. Warnings
  and errors stay on standard error; the Jetty log file stays plain. `berliozDev.color` (`auto` by
  default, `always` or `never`) decides: `auto` turns colors off when `NO_COLOR` is set and not
  empty, when `TERM` is `dumb` or with `--console=plain`, and on otherwise. The decision is passed
  to the launcher as `--color=always|never` and to the web application as the `-Dberlioz.color`
  system property, which Berlioz and the app's logging configuration (e.g. a `logback-local.xml`
  pattern, see the user guide) can read.

- `berliozDev.console` (`normal` by default, `quiet`, `verbose` or `legacy`) sets how much Berlioz
  0.14.8 and later report at startup and shutdown, passed as `-Dberlioz.console`; older versions of
  Berlioz ignore it.

### Changed

- A failure to start is reported as an `[ERROR]` line, and the launcher exits with status 1: it
  used to say `[WARNING]` for a port in use, and other failures were a bare stack trace. The line
  is followed by the processes holding the port, by the stack trace in gray when the failure is
  unexpected, or by nothing more for an invalid launcher option.
- Port warnings look for `lsof` in the system directories (`/usr/sbin`, `/usr/bin`, `/sbin`, `/bin`)
  rather than on the `PATH`; where it is installed elsewhere (e.g. NixOS), they no longer name the
  process holding the port.

## [0.6.0] - 2026-12-11

### Added

- `berliozDev.persistentSessions` (off by default) keeps sessions across restarts, so that you stay
  logged in after restarting the server. They are saved in `build/berlioz-dev/sessions`, made private
  to the user where the file system supports it; a session that can no longer be read (e.g. the class of an attribute has changed) is
  deleted and the request gets a new one. A local convenience: `jettyConfig` notes it but does not
  report it as a difference with the Dockerfile. The `session-store-file` module now behaves the same
  way (private directory, unreadable sessions deleted). If the directory cannot be used, the server warns and keeps
  sessions in memory rather than failing to start.

- The launcher warns at startup when the web application keeps Jetty's defaults (`webdefault-ee8.xml`)
  where Berlioz recommends otherwise: directory listings (`dirAllowed`), welcome files not served by
  servlets (`welcomeServlets`), and `*.jsp`-like requests going to Jetty's JSP servlet (500 instead of
  404) or to the default servlet (which serves the source of such a file). These settings come from
  the web application, so they are the same in production; the user guide shows how to set them.

### Fixed

- `tokens.put(...)` and `filteredFiles.add(...)` dropped the defaults (`APP_VERSION`, `APP_DATE`,
  `WEB-INF/config/config.xml`), so `@APP_VERSION@` was left as is in the WAR: they now add to them, as
  documented. `tokens = ...` and `filteredFiles = ...` still replace them.
- `appRun` and `appRunDebug` lay out the webapp's jars as `WEB-INF/lib`, as in the WAR, so the web
  application can list them (`ServletContext.getResourcePaths("/WEB-INF/lib/")`): bzadmin's list of
  libraries (Berlioz `ListLibraries`) was empty. The jars are hard-linked (or copied) into
  `build/berlioz-dev/<task>-lib/WEB-INF/lib`, emptied at each start, and Jetty combines that
  directory with the webapp directory; compiled classes stay on the class loader's extra classpath.
- The launcher warns, saying what to do, about a jar left out of `WEB-INF/lib` because another one
  (or one in the webapp's own `WEB-INF/lib`) has the same file name ignoring case, as the WAR can hold
  only one, and about jars with classes in common, which make the application depend on the order
  Jetty loads them in (by file name, as in production, rather than the classpath order as before).
- If the `WEB-INF/lib` directory, or the directory a WAR is extracted into, cannot be emptied (on
  Windows, a file still open in another process), the launcher uses a new directory, or warns,
  instead of failing to start; read-only files are deleted too.
- `--webinf-lib` option of the `DevServer` launcher for this directory; without it, the jars are only
  added to the class loader, as before.

## [0.5.0] - 2026-12-02

### Added

- `appRunWar` task: builds the WAR and runs it as packaged, with the same settings as `appRun`
  (ports, HTTPS, `.env`, JVM arguments, Jetty modules), to check the packaged application before
  building the Docker image. The WAR is extracted into `build/berlioz-dev/appRunWar/webapp`, emptied
  at each start; nothing is reloaded while it runs. Debug it with `--debug-jvm` or the IDE's
  *Debug* action (there is no `appRunWarDebug`).
- `--war` option of the `DevServer` launcher, mutually exclusive with `--webapp`.

### Changed

- First public release: the plugin is published to the Gradle Plugin Portal and the
  `berlioz-dev-server` launcher to Maven Central, instead of a private package registry. Apps
  resolve the plugin with `gradlePluginPortal()` in `pluginManagement` and the launcher with
  `mavenCentral()` in their own repositories, and no longer need registry credentials.

## [0.4.0] - 2026-11-30

### Fixed

- The task no longer hangs silently when the web application leaves non-daemon threads running
  after the server stops: these threads are reported with where they come from and what they are
  doing, idle executor workers are told apart, and the developer can wait for them or stop the task.

## [0.3.0] - 2026-11-30

### Added

- Optional Jetty modules matching the production setup (`berliozDev.jettyModules`):
  `ee8-annotations`, `forwarded`, `requestlog` and `session-store-file`, using the launcher's Jetty
  version.
- `jettyConfig` task: shows the local Jetty configuration as `start.jar` options and compares it with
  the app's Dockerfile, following multi-stage builds (unrelated stages are ignored, named base
  stages are inherited).

## [0.2.0] - 2026-11-28

### Added

- `jettyLog` setting (default `build/berlioz-dev/jetty.log`): Jetty's own logs go to this file, with
  warnings and errors still shown in the console; the web application's SLF4J binding is not
  affected.

### Fixed

- Stopping the server with ENTER no longer causes "Broken pipe" errors in Gradle: only the first
  line of console input is forwarded to the server.

## [0.1.0] - 2026-11-25

Initial release, replacing Gretty.

### Added

- `org.pageseeder.berlioz-dev` Gradle plugin with the `berliozDev` extension and the `appRun` and
  `appRunDebug` tasks, running a Berlioz web application on embedded Jetty 12 (EE8).
- Replacement of `@APP_VERSION@` and `@APP_DATE@` tokens in the filtered files, both in the WAR and
  locally, with webapp changes applied without a restart.
- `hostname` setting, used for the URLs and the self-signed HTTPS certificate (recreated when the
  host name changes).
- `.env` file and required environment variables (`env`, `requiredEnv`).
- Port checks before the server starts and after it stops, naming the process that holds a port.
- Configuration cache support, and a clear error on Gradle versions older than 8.5.

[Unreleased]: ../../compare/v0.7.0...HEAD
[0.7.0]: ../../compare/v0.6.0...v0.7.0
[0.6.0]: ../../compare/v0.5.0...v0.6.0
[0.5.0]: ../../compare/v0.4.0...v0.5.0
[0.4.0]: ../../compare/v0.3.0...v0.4.0
[0.3.0]: ../../compare/v0.2.0...v0.3.0
[0.2.0]: ../../compare/v0.1.0...v0.2.0
[0.1.0]: ../../releases/tag/v0.1.0
