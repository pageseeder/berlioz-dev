plugins {
  base
  id("org.jreleaser") version "1.27.0"
}

// JAR metadata shared by both modules (as in Berlioz): manifest attributes and the licence in META-INF
val jarTitles = mapOf(
  "berlioz-dev-gradle-plugin" to "Berlioz dev Gradle plugin",
  "berlioz-dev-server" to "Berlioz dev server"
)
val moduleNames = mapOf(
  "berlioz-dev-gradle-plugin" to "org.pageseeder.berlioz.dev.gradle",
  "berlioz-dev-server" to "org.pageseeder.berlioz.dev.server"
)
val licenceFile = file("LICENSE")

subprojects {
  tasks.withType<Jar>().configureEach {
    from(licenceFile) {
      into("META-INF")
    }
  }
  tasks.withType<Jar>().matching { it.name == "jar" }.configureEach {
    manifest {
      attributes(
        "Automatic-Module-Name" to moduleNames.getValue(project.name),
        "Implementation-Vendor" to "Allette Systems",
        "Implementation-Vendor-Id" to "org.pageseeder.berlioz",
        "Implementation-Title" to jarTitles.getValue(project.name),
        "Implementation-Version" to project.version.toString(),
        "Implementation-URL" to "https://github.com/pageseeder/berlioz-dev",
        "Bundle-License" to "Apache-2.0",
        "Build-Jdk-Spec" to "17"
      )
    }
  }
}

jreleaser {
  configFile.set(file("jreleaser.toml"))
}
