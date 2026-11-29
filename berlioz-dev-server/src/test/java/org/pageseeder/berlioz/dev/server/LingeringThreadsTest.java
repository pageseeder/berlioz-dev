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
    Thread finishing = new Thread(() -> sleep(200), "test-finishing");
    finishing.start();
    assertFalse(LingeringThreads.find(Duration.ofSeconds(5)).contains(finishing));
  }

  @Test
  void attributesThreadsToWebappByContextClassLoader() throws Exception {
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
      sleep(100);
      String message = LingeringThreads.describe(List.of(worker), webapp);
      assertTrue(message.contains("\"accounts.data\" (started by the web application): idle executor thread"), message);
    } finally {
      executor.shutdownNow();
    }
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

  private static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }
}
