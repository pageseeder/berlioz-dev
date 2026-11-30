plugins {
  `java-library`
  `maven-publish`
}

description = "Embedded Jetty 12 (EE8) launcher for running a Berlioz web application locally"

tasks.withType<JavaCompile>().configureEach {
  options.release = 17
}

java {
  withSourcesJar()
  withJavadocJar()
}

// In gradle.properties, shared with the plugin (optional Jetty modules)
val jettyVersion = providers.gradleProperty("jettyVersion").get()

dependencies {
  api("org.eclipse.jetty.ee8:jetty-ee8-webapp:$jettyVersion")
  // Optional Jetty modules with their own jars (e.g. ee8-annotations) are added by the plugin, see JettyModule
  // Its appender is redirected to a file (JettyLog)
  implementation("org.eclipse.jetty:jetty-slf4j-impl:$jettyVersion")
}

// Gradle stages the server locally; JReleaser validates, signs and uploads those files to Central.
publishing {
  publications {
    create<MavenPublication>("maven") {
      from(components["java"])
      pom {
        name.set("Berlioz dev server")
        description.set(project.description)
        url.set("https://github.com/pageseeder/berlioz-dev")
        licenses {
          license {
            name.set("The Apache License, Version 2.0")
            url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
          }
        }
        developers {
          developer {
            id.set("pageseeder")
            name.set("PageSeeder developers")
            url.set("https://github.com/pageseeder")
          }
        }
        scm {
          url.set("https://github.com/pageseeder/berlioz-dev")
          connection.set("scm:git:https://github.com/pageseeder/berlioz-dev.git")
          developerConnection.set("scm:git:ssh://git@github.com/pageseeder/berlioz-dev.git")
        }
      }
    }
  }
  repositories {
    maven {
      name = "Staging"
      url = uri(rootProject.layout.buildDirectory.dir("staging-deploy"))
    }
  }
}

dependencies {
  testImplementation(platform("org.junit:junit-bom:6.1.3"))
  testImplementation("org.junit.jupiter:junit-jupiter")
  testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
  useJUnitPlatform()
}
