package org.pageseeder.berlioz.dev.gradle;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

/**
 * Prints the Jetty configuration of {@code appRun} as {@code start.jar} options and, when there is a
 * Dockerfile, the differences with the Jetty configuration of its image (see {@link DockerfileJetty}).
 *
 * <p>It reads the Dockerfile each time it runs.
 */
@UntrackedTask(because = "It prints a report and reads the Dockerfile each time")
public abstract class JettyConfigTask extends DefaultTask {

  /**
   * Creates the task; Gradle instantiates it and the plugin sets its inputs.
   *
   * <p>Public, not protected: Gradle's instantiator only uses public constructors.
   */
  @SuppressWarnings("java:S5993")
  public JettyConfigTask() {
  }

  /** {@return the optional Jetty modules of {@code appRun} (see {@link JettyModule})} */
  @Input
  public abstract SetProperty<String> getJettyModules();

  /** {@return whether {@code appRun} listens on HTTPS} */
  @Input
  public abstract Property<Boolean> getHttpsEnabled();

  /** {@return whether {@code appRun} keeps sessions across restarts (a local setting, not compared)} */
  @Input
  public abstract Property<Boolean> getPersistentSessions();

  /** {@return the pattern of the jars scanned for web fragments and resources (unset for Jetty's default)} */
  @Input
  @Optional
  public abstract Property<String> getWebInfIncludeJarPattern();

  /** {@return the Jetty version of {@code appRun}} */
  @Input
  public abstract Property<String> getJettyVersion();

  /** {@return the Dockerfile to compare with, ignored if it does not exist} */
  @Internal
  public abstract RegularFileProperty getDockerfile();

  /**
   * Prints the local Jetty configuration and, when the Dockerfile exists, its differences with it.
   *
   * @throws java.io.UncheckedIOException if the Dockerfile cannot be read
   */
  @TaskAction
  public void report() {
    JettyConfigReport.Local local = new JettyConfigReport.Local(getJettyVersion().get(),
        JettyModule.resolve(getJettyModules().get()), getHttpsEnabled().get(),
        getWebInfIncludeJarPattern().getOrNull(), getPersistentSessions().get());
    File dockerfile = getDockerfile().isPresent() ? getDockerfile().get().getAsFile() : null;
    DockerfileJetty docker = null;
    if (dockerfile != null && dockerfile.isFile()) {
      try {
        docker = DockerfileJetty.parse(Files.readString(dockerfile.toPath()));
      } catch (IOException ex) {
        throw new UncheckedIOException(ex);
      }
    }
    String report = JettyConfigReport.format(local, dockerfile == null ? null : dockerfile.getPath(), docker);
    if (docker == null) {
      report += "\nNo Dockerfile to compare with" + (dockerfile == null ? "" : " (" + dockerfile + " not found)")
          + ": set berliozDev.dockerfile.\n";
    }
    getLogger().quiet(report);
  }

}
