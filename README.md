# Berlioz dev server

Gradle plugin (`org.pageseeder.berlioz-dev`) running a Berlioz web application locally on embedded
Jetty 12 (EE8), replacing Gretty. It adds `appRun` / `appRunDebug` (debugger on port 5005), configured
with the `berliozDev { ... }` extension, and runs the WAR's classpath minus `providedRuntime`.
Optional Jetty modules (`ee8-annotations`, `forwarded`, `requestlog`, `session-store-file`) match the
production setup, and `jettyConfig` compares the local Jetty configuration with the app's Dockerfile.

The plugin replaces `@APP_VERSION@` (the project version) and `@APP_DATE@` in
`WEB-INF/config/config.xml`, both in the WAR and locally: `appRun` serves `build/berlioz-dev/webapp`,
a copy of `src/main/webapp` kept in sync every 500 ms.

**See the [user guide](docs/user-guide.md)** for setup, configuration, HTTPS, `.env` files,
debugging, migrating from Gretty and troubleshooting.

## Modules

| Module | Purpose |
|---|---|
| `berlioz-dev-gradle-plugin` | The plugin and `berliozDev` extension (tested with TestKit) |
| `berlioz-dev-server` | The `DevServer` launcher; pins the Jetty version, keep it in line with the apps' Docker images |

The plugin resolves `org.pageseeder.berlioz:berlioz-dev-server` with its own version, so both modules
are always released together (version in `gradle.properties`).

## Using it

After a release is published, resolve the plugin from the Gradle Plugin Portal and the launcher from
Maven Central. The app's `settings.gradle.kts` should include `gradlePluginPortal()` in
`pluginManagement.repositories` and `mavenCentral()` in its project repositories. Then apply the
matching plugin version:

```kotlin
plugins {
  id("org.pageseeder.berlioz-dev") version "0.5.0"
}
```

The launcher is resolved from the app's own repositories. Version `0.5.0` is an example of the
planned release; it is not available until both publications are complete. See the
[user guide](docs/user-guide.md) for details.

## Developing

```shell
./gradlew build                  # compile + tests
./gradlew publishToMavenLocal    # for testing with mavenLocal()
```

To try changes in an app without publishing, from the app: `./gradlew appRun --include-build ../berlioz-dev`.

## Releasing

Publish `berlioz-dev-server` to Maven Central, then publish the matching plugin version to the
Gradle Plugin Portal. The published version comes from `gradle.properties` or a release command's
`-Pversion` override. Use the same final version for both publications.

Tag the commit used for publication with a `v` prefix (for example, `v0.5.0` for version `0.5.0`).
The `v` is part of the Git tag, not the Maven version. Pushing a tag does not publish the packages.

### Gradle Plugin Portal preparation

The plugin module is configured for the Gradle Plugin Portal. Keep the Portal keys in your personal
`~/.gradle/gradle.properties` (or use `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET` in CI). To inspect
the publication tasks without uploading anything, run:

```shell
./gradlew :berlioz-dev-gradle-plugin:tasks --group "Plugin Portal"
```

The Portal accepts only final versions. While this project is at `0.5.0-SNAPSHOT`, validate a proposed
release version without changing `gradle.properties` or uploading an artifact:

```shell
./gradlew :berlioz-dev-gradle-plugin:publishPlugins --validate-only -Pversion=0.5.0
```

Before publishing the plugin, make `org.pageseeder.berlioz:berlioz-dev-server` available from a public
Maven repository at the same version. The `appRun` tasks resolve that launcher from the consuming
project's repositories; publishing the plugin to the Portal does not publish the launcher.

### Maven Central preparation

Only the `berlioz-dev-server` module needs Maven Central; the Gradle plugin is published separately
to the Plugin Portal. Gradle stages the server JAR, sources, Javadoc and POM locally. JReleaser
checks the publication, signs it and uploads it to the Central Portal.

To publish, the release operator needs access to the `org.pageseeder.berlioz` namespace in the
[Central Portal](https://central.sonatype.com/), a Portal user token and a GPG signing key. JReleaser
reads these from personal `systemProp.jreleaser.*` Gradle properties (as in Berlioz and BZAdmin) or
CI secrets. Check that the Sonatype properties use `mavencentral` names for the Central Portal
deployer; older `nexus2`/OSSRH properties do not configure this deployer. For the Portal Publisher API,
set `systemProp.jreleaser.mavencentral.sonatype.token` to the Base64 encoding of the Portal user-token
username and password joined with `:`; replace any existing `sonatype.password` property so it cannot
override the bearer token. The Gradle Plugin Portal keys are separate credentials. With
`signing.pgp.mode = "FILE"`, set
`systemProp.jreleaser.gpg.public.key` and `systemProp.jreleaser.gpg.secret.key` to paths to the
armored key files, and `systemProp.jreleaser.gpg.passphrase` to the signing passphrase.

While the project is at `0.5.0-SNAPSHOT`, prepare a proposed final version locally without changing
`gradle.properties` or uploading anything:

```shell
./gradlew clean :berlioz-dev-server:publishMavenPublicationToStagingRepository -Pversion=0.5.0
./gradlew jreleaserConfig --deploy -Pversion=0.5.0
./gradlew jreleaserDeploy --dryrun -Pversion=0.5.0
```

Inspect `build/staging-deploy/` before uploading. When the final version is ready, upload the staged
server to Central's validation queue:

```shell
./gradlew jreleaserDeploy -Pversion=0.5.0
```

The JReleaser configuration stops at the upload stage. Review and publish the validated deployment
in the Central Portal. Once the server is available from Maven Central, publish the matching plugin
version to the Gradle Plugin Portal:

```shell
./gradlew :berlioz-dev-gradle-plugin:publishPlugins -Pversion=0.5.0
```

The first Plugin Portal submission undergoes manual review before it becomes available to users.

## Licence

[Apache License 2.0](LICENSE)
