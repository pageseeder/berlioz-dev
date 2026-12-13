package org.pageseeder.berlioz.dev.gradle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Task;
import org.gradle.api.logging.Logger;
import org.gradle.api.provider.Provider;

/**
 * Checks the ports of the dev server, either before it starts (failing with a warning that names
 * the processes holding them) or after it stops (warning if they are still held).
 *
 * <p>A class rather than a lambda, so that the task can be stored in the configuration cache.
 */
final class CheckPortsAction implements Action<Task> {

  enum When { BEFORE_START, AFTER_STOP }

  private final Provider<Integer> httpPort;

  private final Provider<Integer> httpsPort;

  private final Provider<Integer> debugPort;

  private final When when;

  private final ConsoleColor color;

  CheckPortsAction(Provider<Integer> httpPort, Provider<Integer> httpsPort, Provider<Integer> debugPort, When when,
                   ConsoleColor color) {
    this.httpPort = httpPort;
    this.httpsPort = httpsPort;
    this.debugPort = debugPort;
    this.when = when;
    this.color = color;
  }

  @Override
  @SuppressWarnings("java:S2629") // Warnings only when a port is busy, after Ports.owners (lsof): formatting is negligible
  public void execute(Task task) {
    boolean colored = ConsoleColor.ALWAYS.equals(this.color.resolve());
    Map<String, Integer> ports = new LinkedHashMap<>();
    if (this.httpPort.isPresent()) ports.put(label("HTTP", "httpPort", colored), this.httpPort.get());
    if (this.httpsPort.isPresent()) ports.put(label("HTTPS", "httpsPort", colored), this.httpsPort.get());
    if (this.debugPort.isPresent()) ports.put(label("debugger", "debugPort", colored), this.debugPort.get());

    Logger logger = task.getLogger();
    List<String> busy = new ArrayList<>();
    StringBuilder message = new StringBuilder();
    for (Map.Entry<String, Integer> entry : ports.entrySet()) {
      int port = entry.getValue();
      if (Ports.isFree(port)) continue;
      busy.add(Integer.toString(port));
      List<String> owners = Ports.owners(port);
      message.append("\n  ").append(port).append(" (").append(entry.getKey()).append(')');
      message.append(owners.isEmpty() ? "" : " is held by " + String.join(", ", owners));
    }

    if (this.when == When.BEFORE_START) {
      if (busy.isEmpty()) return;
      logger.warn("\n{}\n", ConsoleColor.warning("""
          [WARNING] Unable to start the Berlioz dev server: port(s) already in use:%s
          Stop the process(es) holding them, or use other ports.""".formatted(message), colored));
      throw new GradleException("Port(s) already in use: " + String.join(", ", busy));
    }

    if (busy.isEmpty()) {
      logger.lifecycle(ConsoleColor.detail("Berlioz dev server stopped; port(s) " + ports.values() + " released.", colored));
    } else {
      logger.warn("\n{}\n", ConsoleColor.warning("""
          [WARNING] The Berlioz dev server stopped but port(s) are still in use:%s
          Another process may have taken them, or the server may still be running: stop it before the next run \
          (e.g. kill <pid>).""".formatted(message), colored));
    }
  }

  /** The port's label, with the name of its setting in lavender if colored. */
  private static String label(String name, String setting, boolean colored) {
    return name + ", " + ConsoleColor.code("berliozDev { " + setting + " }", colored);
  }

}
