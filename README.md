# Berlioz dev server

A Gradle plugin (`org.pageseeder.berlioz-dev`) that runs a [Berlioz](https://github.com/pageseeder/berlioz)
web application on your machine the way it runs in production. Edit a stylesheet, reload the page,
and see the change.

## Why

Berlioz is a simple, Java-based web framework that uses XSLT for rendering and a URI template notation to 
allocate services. It is implemented as a set of servlets. Berlioz developers usually run their apps as
on a local Jetty server. In production, it usually runs in a Docker image on Jetty 12 (EE8).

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
  built in, and sessions can be kept across restarts (`persistentSessions`).
- The console output is colored (the "started" block, warnings, errors) unless Gradle's console is
  plain or `NO_COLOR` is set (`color`); the app's logging and Berlioz can follow with the
  `berlioz.color` system property.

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

The plugin is published to the Gradle Plugin Portal (Gradle's default for plugins) and its launcher
to Maven Central, which must be in the app's repositories. Apply the plugin:

```kotlin
plugins {
  id("org.pageseeder.berlioz-dev") version "0.6.0"
}
```

The launcher is resolved from the app's own repositories. See the [user guide](docs/user-guide.md)
for the details.

## Developing

```shell
./gradlew build                  # compile + tests
./gradlew publishToMavenLocal    # for testing with mavenLocal()
```

To try changes in an app without publishing, from the app: `./gradlew appRun --include-build ../berlioz-dev`.

## Releasing

`berlioz-dev-server` is published to Maven Central (staged by Gradle, then validated, signed and
uploaded by JReleaser), and the plugin to the Gradle Plugin Portal. Both use the version in
`gradle.properties` and must be released together: publish the server first, since the plugin
resolves it with its own version. The Portal accepts only final versions.

### Credentials

Keep these in your personal `~/.gradle/gradle.properties` (or CI secrets), never in this repository:

- Gradle Plugin Portal: `gradle.publish.key` and `gradle.publish.secret` (or the
  `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET` environment variables).
- Central Portal: access to the `org.pageseeder.berlioz` namespace in the
  [Central Portal](https://central.sonatype.com/), and the Portal user token in
  `systemProp.jreleaser.mavencentral.sonatype.username` and
  `systemProp.jreleaser.mavencentral.sonatype.password` (the same properties as the other
  PageSeeder projects released with JReleaser, such as Berlioz).
- Signing (`signing.pgp.mode = "FILE"`): `systemProp.jreleaser.gpg.public.key` and
  `systemProp.jreleaser.gpg.secret.key` (paths to the armored key files) and
  `systemProp.jreleaser.gpg.passphrase`.

### Steps

1. Move the changes to a dated section of [CHANGELOG.md](CHANGELOG.md), set `version=` in
   `gradle.properties` to the release version and update the version in the setup examples.
2. Build, stage the server and check the release without uploading anything:

   ```shell
   ./gradlew clean build :berlioz-dev-server:publishMavenPublicationToStagingRepository
   ./gradlew jreleaserDeploy --dryrun
   ./gradlew :berlioz-dev-gradle-plugin:publishPlugins --validate-only
   ```

   Inspect `build/staging-deploy/` (JAR, sources, Javadoc, POM).
3. Upload the server to the Central Portal: `./gradlew jreleaserDeploy`. JReleaser stops at the
   upload stage: review the validated deployment in the Central Portal and publish it there.
4. Once the server is available from Maven Central, publish the plugin:
   `./gradlew :berlioz-dev-gradle-plugin:publishPlugins`. The first submission of a plugin is
   reviewed manually by the Portal before it becomes available.
5. Tag the release commit with a `v` prefix (for example, `v0.5.0` for version `0.5.0`; the `v` is
   not part of the Maven version). Pushing a tag does not publish anything.
6. Bump `version=` to the next `-SNAPSHOT`.

## Licence

[Apache License 2.0](LICENSE)
