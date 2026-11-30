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

In the app's `settings.gradle.kts`, add the GitLab package registry to
`pluginManagement { repositories { ... } }`, then apply the plugin:

```kotlin
plugins {
  id("org.pageseeder.berlioz-dev") version "0.4.0"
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

Tag the commit used for publication with a `v` prefix (for example, `v0.3.0` for version `0.3.0`).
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
checks the publication, signs it and uploads it to the Central Portal. The existing private GitLab
`publish` command does not upload to Central.

To publish, the release operator needs access to the `org.pageseeder.berlioz` namespace in the
[Central Portal](https://central.sonatype.com/), a Portal user token and a GPG signing key. JReleaser
reads these from personal `systemProp.jreleaser.*` Gradle properties (as in Berlioz and BZAdmin) or
CI secrets. Check that the Sonatype properties use `mavencentral` names for the Central Portal
deployer; older `nexus2`/OSSRH properties do not configure this deployer. The Gradle Plugin Portal
keys are separate credentials. With `signing.pgp.mode = "FILE"`, set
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
version to the Gradle Plugin Portal.

## Licence

[Apache License 2.0](LICENSE)
