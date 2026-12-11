package org.pageseeder.berlioz.dev.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Stream;

import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import org.eclipse.jetty.ee8.servlet.ServletContextHandler;
import org.eclipse.jetty.ee8.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class SessionsTest {

  @TempDir
  Path dir;

  @Test
  void keepsSessionsAcrossRestarts() throws Exception {
    Path store = this.dir.resolve("sessions");
    String cookie;
    try (Running server = Running.start(store)) {
      HttpResponse<String> set = server.get("/set?value=hello", null);
      cookie = sessionCookie(set);
      assertEquals("hello", server.get("/get", cookie).body());
    }
    try (Running server = Running.start(store)) {
      assertEquals("hello", server.get("/get", cookie).body());
    }
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void makesTheDirectoryPrivate() throws Exception {
    Path store = this.dir.resolve("sessions");
    Files.createDirectories(store);
    Files.setPosixFilePermissions(store, PosixFilePermissions.fromString("rwxr-xr-x"));
    try (Running server = Running.start(store)) {
      assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(store)));
    }
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void makesItsOwnReadOnlyDirectoryWritableAgain() throws Exception {
    Path store = this.dir.resolve("sessions");
    Path other = Files.writeString(Files.createDirectories(store).resolve("not-a-session.txt"), "keep");
    Files.setPosixFilePermissions(store, PosixFilePermissions.fromString("r-xr-xr-x"));
    String cookie;
    try (Running server = Running.start(store)) {
      assertEquals(store, server.store());
      cookie = sessionCookie(server.get("/set?value=hello", null));
    }
    try (Running server = Running.start(store)) {
      assertEquals("hello", server.get("/get", cookie).body());
    }
    assertEquals("keep", Files.readString(other));
  }

  @Test
  void replacesAFileInPlaceOfTheDirectory() throws Exception {
    Path store = this.dir.resolve("sessions");
    Files.writeString(store, "not a directory");
    String cookie;
    try (Running server = Running.start(store)) {
      cookie = sessionCookie(server.get("/set?value=hello", null));
    }
    assertTrue(Files.isDirectory(store));
    try (Running server = Running.start(store)) {
      assertEquals("hello", server.get("/get", cookie).body());
    }
  }

  @Test
  void keepsSessionsInMemoryWhenTheDirectoryCannotBeUsed() throws Exception {
    Files.writeString(this.dir.resolve("build"), "a file, not a directory");
    Path store = this.dir.resolve("build/sessions");
    try (Running server = Running.start(store)) {
      assertNull(server.store());
      String cookie = sessionCookie(server.get("/set?value=hello", null));
      assertEquals("hello", server.get("/get", cookie).body());
    }
  }

  @Test
  void dropsSessionsThatCannotBeRead() throws Exception {
    Path store = this.dir.resolve("sessions");
    String cookie;
    try (Running server = Running.start(store)) {
      cookie = sessionCookie(server.get("/set?value=hello", null));
    }
    List<Path> files = files(store);
    assertEquals(1, files.size(), files.toString());
    // As if the class of an attribute had changed since
    Files.writeString(files.get(0), "not a serialized session");
    try (Running server = Running.start(store)) {
      HttpResponse<String> get = server.get("/get", cookie);
      assertEquals(200, get.statusCode());
      assertEquals("none", get.body());
      assertTrue(files(store).isEmpty(), files(store).toString());
    }
  }

  @Test
  void keepsSessionsWithAttributesThatCannotBeSerializedInMemory() throws Exception {
    Path store = this.dir.resolve("sessions");
    try (Running server = Running.start(store)) {
      HttpResponse<String> set = server.get("/set-unserializable", null);
      assertEquals(200, set.statusCode());
      String cookie = sessionCookie(set);
      HttpResponse<String> get = server.get("/get", cookie);
      assertEquals("unserializable", get.body());
      assertNotEquals(null, cookie);
    }
  }

  private static String sessionCookie(HttpResponse<?> response) {
    return response.headers().allValues("Set-Cookie").stream()
        .filter(c -> c.startsWith("JSESSIONID="))
        .map(c -> c.substring(0, c.indexOf(';') < 0 ? c.length() : c.indexOf(';')))
        .findFirst().orElseThrow(() -> new AssertionError("No session cookie: " + response.headers()));
  }

  private static List<Path> files(Path store) throws IOException {
    try (Stream<Path> files = Files.list(store)) {
      return files.toList();
    }
  }

  /** Sets or reads the session attribute {@code value}. */
  public static final class SessionServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse res) throws IOException {
      String body;
      switch (req.getPathInfo()) {
        case "/set" -> {
          req.getSession(true).setAttribute("value", req.getParameter("value"));
          body = "ok";
        }
        case "/set-unserializable" -> {
          req.getSession(true).setAttribute("value", new Object() {
            @Override
            public String toString() {
              return "unserializable";
            }
          });
          body = "ok";
        }
        default -> {
          HttpSession session = req.getSession(false);
          Object value = session == null ? null : session.getAttribute("value");
          body = value == null ? "none" : value.toString();
        }
      }
      res.setContentType("text/plain");
      res.getWriter().write(body);
    }
  }

  private record Running(Server server, int port, HttpClient client, Path store) implements AutoCloseable {

    static Running start(Path store) throws Exception {
      Server server = new Server();
      ServerConnector connector = new ServerConnector(server);
      connector.setPort(0);
      server.addConnector(connector);
      Path saved = Sessions.store(server, store);
      ServletContextHandler context = new ServletContextHandler(ServletContextHandler.SESSIONS);
      context.setContextPath("/");
      context.addServlet(new ServletHolder(new SessionServlet()), "/*");
      server.setHandler(context);
      server.start();
      return new Running(server, connector.getLocalPort(), HttpClient.newHttpClient(), saved);
    }

    HttpResponse<String> get(String path, String cookie) throws Exception {
      HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path));
      if (cookie != null) request.header("Cookie", cookie);
      return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Override
    public void close() throws Exception {
      this.server.stop();
    }
  }

}
