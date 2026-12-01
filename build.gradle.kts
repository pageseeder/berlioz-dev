plugins {
  base
  id("org.jreleaser") version "1.27.0"
}

jreleaser {
  configFile.set(file("jreleaser.toml"))
}
