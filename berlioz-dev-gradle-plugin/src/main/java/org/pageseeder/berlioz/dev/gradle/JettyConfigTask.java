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

  @Input
  public abstract SetProperty<String> getJettyModules();

  @Input
  public abstract Property<Boolean> getHttpsEnabled();

  @Input
  public abstract Property<Boolean> getPersistentSessions();

  @Input
  @Optional
  public abstract Property<String> getWebInfIncludeJarPattern();

  /** The Jetty version of {@code appRun}. */
  @Input
  public abstract Property<String> getJettyVersion();

  /** The Dockerfile to compare with, ignored if it does not exist. */
  @Internal
  public abstract RegularFileProperty getDockerfile();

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
