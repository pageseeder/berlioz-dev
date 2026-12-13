package org.pageseeder.berlioz.dev.server;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Finds the non-daemon threads still running once the server has stopped: they keep the JVM, and
 * so the Gradle task, running after Jetty and the web application are gone.
 *
 * <p>A thread is attributed to the web application when its context class loader is the web
 * application class loader (or a child of it), as threads started by the web application inherit it.
 */
final class LingeringThreads {

  private static final long POLL_INTERVAL_MS = 100;

  private LingeringThreads() {
  }

  /**
   * Returns the non-daemon threads other than the current one that are still alive after the grace
   * period, which lets threads that are about to finish do so; returns as soon as there are none.
   */
  static List<Thread> find(Duration grace) throws InterruptedException {
    return find(grace, LingeringThreads::current);
  }

  /** Allows the polling behavior to be checked without counting the test runner's threads. */
  static List<Thread> find(Duration grace, Supplier<List<Thread>> threads) throws InterruptedException {
    long deadline = System.nanoTime() + grace.toNanos();
    while (true) {
      List<Thread> lingering = threads.get();
      if (lingering.isEmpty() || System.nanoTime() >= deadline) return lingering;
      Thread.sleep(POLL_INTERVAL_MS);
    }
  }

  private static List<Thread> current() {
    Thread self = Thread.currentThread();
    List<Thread> lingering = new ArrayList<>();
    for (Thread thread : Thread.getAllStackTraces().keySet()) {
      if (thread != self && thread.isAlive() && !thread.isDaemon() && !"DestroyJavaVM".equals(thread.getName())) {
        lingering.add(thread);
      }
    }
    lingering.sort(Comparator.comparing(Thread::getName));
    return lingering;
  }

  /**
   * Describes the threads for the console, flagging those started by the web application and
   * showing where each one is, ignoring JDK frames when possible. It only informs: whether to wait
   * for the threads or to stop the task is left to the developer. The text is a warning, without
   * the {@code [WARNING]} prefix of {@link Console#warn(String)}.
   */
  static String describe(List<Thread> threads, ClassLoader webapp) {
    StringBuilder message = new StringBuilder("Non-daemon thread(s) still running after the Berlioz dev server stopped,"
        + " which keep the JVM, and so the Gradle task, running:\n");
    Map<Thread, StackTraceElement[]> traces = Thread.getAllStackTraces();
    boolean idleExecutor = false;
    for (Thread thread : threads) {
      StackTraceElement[] trace = traces.getOrDefault(thread, thread.getStackTrace());
      idleExecutor |= isIdleExecutor(trace);
      message.append("  ").append(Console.code("\"" + thread.getName() + '"'));
      if (isFromWebapp(thread, webapp)) message.append(" (started by the web application)");
      message.append(where(trace)).append('\n');
    }
    message.append("The task ends once these threads finish.");
    if (idleExecutor) message.append(" Idle executor workers may stay alive until their executor is shut down"
        + " or an idle timeout expires.");
    message.append(" Press Ctrl+C or stop the Gradle task to end it now.\n")
        .append("They should be stopped with the web application (e.g. in ServletContextListener.contextDestroyed).");
    return message.toString();
  }

  static boolean isFromWebapp(Thread thread, ClassLoader webapp) {
    if (webapp == null) return false;
    for (ClassLoader loader = thread.getContextClassLoader(); loader != null; loader = loader.getParent()) {
      if (loader == webapp) return true;
    }
    return false;
  }

  /**
   * Where the thread is: the first frame outside the JDK; otherwise, for a JDK executor waiting for
   * tasks, that it is an idle executor thread; otherwise the top frame.
   */
  static String where(StackTraceElement[] trace) {
    if (trace == null || trace.length == 0) return "";
    for (StackTraceElement frame : trace) {
      if (!isJdk(frame.getClassName())) return " at " + frame;
    }
    if (isIdleExecutor(trace)) return ": idle executor thread (waiting for tasks)";
    return " at " + trace[0];
  }

  /** Whether the thread is waiting for tasks in a JDK executor without application frames. */
  static boolean isIdleExecutor(StackTraceElement[] trace) {
    if (trace == null) return false;
    boolean waitingForTask = false;
    for (StackTraceElement frame : trace) {
      if (!isJdk(frame.getClassName())) return false;
      if (frame.getClassName().equals("java.util.concurrent.ThreadPoolExecutor") && frame.getMethodName().equals("getTask")) {
        waitingForTask = true;
      }
    }
    return waitingForTask;
  }

  private static boolean isJdk(String className) {
    return className.startsWith("java.") || className.startsWith("javax.") || className.startsWith("jdk.")
        || className.startsWith("sun.") || className.startsWith("com.sun.");
  }
}
