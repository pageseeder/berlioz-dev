package org.pageseeder.berlioz.dev.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class LingeringThreadsTest {

  @Test
  void findsNonDaemonThreadsButNotDaemonOnes() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    Thread lingering = new Thread(() -> await(release), "test-lingering");
    Thread daemon = new Thread(() -> await(release), "test-daemon");
    daemon.setDaemon(true);
    lingering.start();
    daemon.start();
    try {
      List<Thread> found = LingeringThreads.find(Duration.ZERO);
      assertTrue(found.contains(lingering));
      assertFalse(found.contains(daemon));
      assertFalse(found.contains(Thread.currentThread()));
    } finally {
      release.countDown();
      lingering.join();
      daemon.join();
    }
  }

  @Test
  void waitsForThreadsFinishingDuringGracePeriod() throws Exception {
    Thread finishing = new Thread(() -> await(new CountDownLatch(1), Duration.ofMillis(200)), "test-finishing");
    finishing.start();
    long started = System.nanoTime();
    try {
      List<Thread> found = LingeringThreads.find(Duration.ofSeconds(5),
          () -> finishing.isAlive() ? List.of(finishing) : List.of());
      assertTrue(found.isEmpty());
      assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofSeconds(2)) < 0,
          "The scan should return shortly after the thread finishes");
    } finally {
      finishing.join();
    }
  }

  @Test
  void reportsThreadsStillRunningAfterGracePeriod() throws Exception {
    Thread running = new Thread(() -> {}, "test-running");
    long started = System.nanoTime();
    List<Thread> found = LingeringThreads.find(Duration.ofMillis(300), () -> List.of(running));
    assertEquals(List.of(running), found);
    assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofMillis(300)) >= 0,
        "The scan should wait for the grace period");
  }

  @Test
  void attributesThreadsToWebappByContextClassLoader() {
    ClassLoader webapp = new URLClassLoader(new URL[0], null);
    ClassLoader child = new URLClassLoader(new URL[0], webapp);
    Thread thread = new Thread(() -> {}, "test");
    thread.setContextClassLoader(child);
    assertTrue(LingeringThreads.isFromWebapp(thread, webapp));
    thread.setContextClassLoader(getClass().getClassLoader());
    assertFalse(LingeringThreads.isFromWebapp(thread, webapp));
    assertFalse(LingeringThreads.isFromWebapp(thread, null));
  }

  @Test
  void describesIdleExecutorThread() throws Exception {
    ClassLoader webapp = new URLClassLoader(new URL[0], null);
    ScheduledExecutorService executor = new ScheduledThreadPoolExecutor(1, task -> {
      Thread thread = new Thread(task, "accounts.data");
      thread.setContextClassLoader(webapp);
      return thread;
    });
    try {
      CountDownLatch started = new CountDownLatch(1);
      executor.execute(started::countDown);
      started.await();
      Thread worker = LingeringThreads.find(Duration.ZERO).stream()
          .filter(t -> t.getName().equals("accounts.data")).findFirst().orElseThrow();
      // Let the worker go back to waiting for tasks
      long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
      while (!LingeringThreads.isIdleExecutor(worker.getStackTrace()) && System.nanoTime() < deadline) {
        Thread.onSpinWait();
      }
      String message = LingeringThreads.describe(List.of(worker), webapp);
      assertTrue(message.contains("\"accounts.data\" (started by the web application): idle executor thread"), message);
      assertTrue(message.contains("Idle executor workers may stay alive until their executor is shut down"
          + " or an idle timeout expires"), message);
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  void describesBusyThreadWithoutIdleExecutorHint() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    Thread busy = new Thread(() -> await(release), "test-busy");
    busy.start();
    try {
      String message = LingeringThreads.describe(List.of(busy), null);
      assertTrue(message.contains("\"test-busy\""), message);
      assertTrue(message.contains("The task ends once these threads finish. Press Ctrl+C"), message);
      assertFalse(message.contains("Idle executor workers"), message);
    } finally {
      release.countDown();
      busy.join();
    }
  }

  @Test
  void recognisesIdleExecutorOnlyWithinJdkFrames() {
    StackTraceElement getTask = new StackTraceElement("java.util.concurrent.ThreadPoolExecutor", "getTask", null, 1);
    StackTraceElement take = new StackTraceElement("java.util.concurrent.LinkedBlockingQueue", "take", null, 1);
    StackTraceElement app = new StackTraceElement("com.example.Job", "run", "Job.java", 7);
    assertTrue(LingeringThreads.isIdleExecutor(new StackTraceElement[] {take, getTask}));
    // A task running in the executor is busy, not idle
    assertFalse(LingeringThreads.isIdleExecutor(new StackTraceElement[] {take, app, getTask}));
    assertFalse(LingeringThreads.isIdleExecutor(new StackTraceElement[] {take, getTask, app}));
    assertFalse(LingeringThreads.isIdleExecutor(new StackTraceElement[0]));
    assertFalse(LingeringThreads.isIdleExecutor(null));
  }

  @Test
  void locatesFirstFrameOutsideJdk() {
    StackTraceElement[] trace = {
        new StackTraceElement("jdk.internal.misc.Unsafe", "park", null, -2),
        new StackTraceElement("java.lang.Thread", "sleep", "Thread.java", 1),
        new StackTraceElement("com.example.Poller", "run", "Poller.java", 42),
    };
    assertEquals(" at com.example.Poller.run(Poller.java:42)", LingeringThreads.where(trace));
    assertEquals("", LingeringThreads.where(new StackTraceElement[0]));
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  private static void await(CountDownLatch latch, Duration timeout) {
    try {
      latch.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }
}
