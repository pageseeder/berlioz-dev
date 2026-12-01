# Berlioz dev server

A Gradle plugin (`org.pageseeder.berlioz-dev`) that runs a [Berlioz](https://github.com/pageseeder/berlioz)
web application on your machine the way it runs in production. Edit a stylesheet, reload the page,
and see the change.

## Why

Berlioz is PageSeeder's Java web framework. A Berlioz application is a WAR (`javax.servlet`) whose
pages are produced by Java generators and rendered with XSLT, configured in XML under `WEB-INF`.
In production, it usually runs in a Docker image on Jetty 12 (EE8).

This plugin runs such an app locally, with a small launcher built for Berlioz apps:

- `./gradlew appRun` builds the classes and starts the app on embedded Jetty 12 (EE8), the same
  Jetty as the Docker image.
- XSLT, configuration and static files are applied without a restart, including the files where
  `@APP_VERSION@` and `@APP_DATE@` are replaced.
- `appRunDebug` adds a debugger on port 5005, and `appRunWar` runs the packaged WAR as it will be
  deployed.
- The same Jetty modules as production can be enabled (`ee8-annotations`, `forwarded`,
  `requestlog`, `session-store-file`), and `jettyConfig` compares the local Jetty configuration with
  the app's Dockerfile.
- HTTPS (with a self-signed certificate), `.env` files and required environment variables are
  built in.

## Goal and design principles

The goal is a local server that behaves like production and stays out of the way during
development.

- **Close to production.** The same Jetty version and modules as the Docker image, the WAR's
  classpath minus `providedRuntime`, and the same token replacement in the WAR and locally.
  Differences are visible: `jettyConfig` reports them instead of hiding them.
- **Conventions over configuration.** A Berlioz app needs no settings to start; everything in
  `berliozDev { ... }` has a sensible default.
- **Few tasks.** A new need becomes a setting, not a task, unless it is truly a different way of
  running the app.
- **A fast edit loop.** Webapp files are synchronised every 500 ms, so XSLT and configuration
  changes apply on the next request; only Java changes need a restart.
- **Clear failures.** A port already in use names the process holding it, missing environment
  variables are listed before the server starts, and threads left running by the app are reported
  rather than hanging the build silently.
- **A well-behaved Gradle plugin.** Compatible with the configuration cache, it runs the server in
  a separate JVM on the app's Java toolchain, so the Gradle JVM never loads Jetty or the app.

**See the [user guide](docs/user-guide.md)** for setup, configuration, HTTPS, `.env` files,
debugging, migrating from Gretty and troubleshooting, and the [changelog](CHANGELOG.md) for what
changed in each version.

## Modules

| Module | Purpose |
|---|---|
| `berlioz-dev-gradle-plugin` | The plugin and `berliozDev` extension (tested with TestKit) |
| `berlioz-dev-server` | The `DevServer` launcher; pins the Jetty version, keep it in line with the apps' Docker images |

The plugin resolves `org.pageseeder.berlioz:berlioz-dev-server` with its own version, so both modules
are always released together (version in `gradle.properties`).

## Using it

In the app's `settings.gradle.kts`, add the GitLab package registry to
`pluginManagement { repositories { ... } }`, then apply the plugin:

```kotlin
plugins {
  id("org.pageseeder.berlioz-dev") version "0.5.0"
}
```

The launcher is resolved from the app's own `repositories`, which must include the same registry.
See the [user guide](docs/user-guide.md) for the details.

## Developing

```shell
./gradlew build                  # compile + tests
./gradlew publishToMavenLocal    # for testing with mavenLocal()
```

To try changes in an app without publishing, from the app: `./gradlew appRun --include-build ../berlioz-dev`.

## Releasing

The modules are published manually to a private GitLab package registry. Set `gitlabMavenUrl` and
`gitlabPrivateToken` in `~/.gradle/gradle.properties`, then run `./gradlew clean build publish`.
The published version comes from `gradle.properties`; both modules and the plugin marker must use
that version. Without `gitlabMavenUrl`, `publish` has no remote repository to publish to.

Before publishing, move the changes to a dated section of [CHANGELOG.md](CHANGELOG.md). Tag the
commit used for publication with a `v` prefix (for example, `v0.3.0` for version `0.3.0`).
The `v` is part of the Git tag, not the Maven version. Pushing a tag does not publish the packages.

## Licence

[Apache License 2.0](LICENSE)
