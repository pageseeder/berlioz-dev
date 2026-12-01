# Berlioz dev server

Gradle plugin (`org.pageseeder.berlioz-dev`) running a Berlioz web application locally on embedded
Jetty 12 (EE8), replacing Gretty. It adds `appRun` / `appRunDebug` (debugger on port 5005) and `appRunWar` (the packaged WAR), configured
with the `berliozDev { ... }` extension, and runs the WAR's classpath minus `providedRuntime`.
Optional Jetty modules (`ee8-annotations`, `forwarded`, `requestlog`, `session-store-file`) match the
production setup, and `jettyConfig` compares the local Jetty configuration with the app's Dockerfile.

The plugin replaces `@APP_VERSION@` (the project version) and `@APP_DATE@` in
`WEB-INF/config/config.xml`, both in the WAR and locally: `appRun` serves `build/berlioz-dev/webapp`,
a copy of `src/main/webapp` kept in sync every 500 ms.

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
