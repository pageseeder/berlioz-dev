package org.pageseeder.berlioz.dev.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.eclipse.jetty.ee8.webapp.WebAppContext;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WebDefaultsTest {

  @TempDir
  Path dir;

  @Test
  void reportsJettyDefaults() throws Exception {
    String warning = checkWebapp(null);
    assertNotNull(warning);
    assertTrue(warning.contains("dirAllowed is true:"), warning);
    assertTrue(warning.contains("welcomeServlets is false"), warning);
    assertTrue(warning.contains("*.jsp, *.jspf, *.jspx, *.xsp, *.JSP, *.JSPF, *.JSPX, *.XSP go to Jetty's JSP servlet"),
        warning);
  }

  @Test
  void acceptsRecommendedSettings() throws Exception {
    assertNull(checkWebapp("""
        <context-param>
          <param-name>org.eclipse.jetty.servlet.Default.dirAllowed</param-name>
          <param-value>false</param-value>
        </context-param>
        <context-param>
          <param-name>org.eclipse.jetty.servlet.Default.welcomeServlets</param-name>
          <param-value>true</param-value>
        </context-param>
        <servlet>
          <servlet-name>not-found</servlet-name>
          <servlet-class>%s</servlet-class>
        </servlet>
        <servlet-mapping>
          <servlet-name>not-found</servlet-name>
          <url-pattern>*.jsp</url-pattern>
          <url-pattern>*.jspf</url-pattern>
          <url-pattern>*.jspx</url-pattern>
          <url-pattern>*.xsp</url-pattern>
          <url-pattern>*.JSP</url-pattern>
          <url-pattern>*.JSPF</url-pattern>
          <url-pattern>*.JSPX</url-pattern>
          <url-pattern>*.XSP</url-pattern>
        </servlet-mapping>
        """.formatted(NotFoundServlet.class.getName())));
  }

  @Test
  void reportsOnlyWhatDiffers() throws Exception {
    String warning = checkWebapp("""
        <servlet>
          <servlet-name>default</servlet-name>
          <init-param>
            <param-name>dirAllowed</param-name>
            <param-value>false</param-value>
          </init-param>
        </servlet>
        <servlet-mapping>
          <servlet-name>default</servlet-name>
          <url-pattern>*.jsp</url-pattern>
        </servlet-mapping>
        """);
    assertNotNull(warning);
    assertFalse(warning.contains("dirAllowed"), warning);
    assertTrue(warning.contains("welcomeServlets is false:"), warning);
    assertTrue(warning.contains("  - *.jspf, *.jspx"), warning);
    assertTrue(warning.contains("  - *.jsp go to the default servlet, which serves the source"), warning);
  }

  @Test
  void readsBooleansAsJetty() {
    assertTrue(WebDefaults.isTrue("TRUE", false));
    assertTrue(WebDefaults.isTrue("yes", false));
    assertFalse(WebDefaults.isTrue("false", true));
    assertTrue(WebDefaults.isTrue(null, true));
  }

  /** The minimal servlet the user guide recommends for JSP-like requests. */
  public static final class NotFoundServlet extends HttpServlet {
    @Override
    protected void service(HttpServletRequest req, HttpServletResponse res) throws IOException {
      res.sendError(HttpServletResponse.SC_NOT_FOUND);
    }
  }

  private String checkWebapp(String webXmlContent) throws Exception {
    Path webapp = Files.createDirectories(dir.resolve("webapp/WEB-INF"));
    if (webXmlContent != null) {
      Files.writeString(webapp.resolve("web.xml"), """
          <?xml version="1.0" encoding="UTF-8"?>
          <web-app xmlns="http://xmlns.jcp.org/xml/ns/javaee" version="4.0">
          %s
          </web-app>
          """.formatted(webXmlContent));
    }
    Server server = new Server();
    ServerConnector connector = new ServerConnector(server);
    connector.setPort(0);
    connector.setHost("127.0.0.1");
    server.addConnector(connector);
    WebAppContext context = new WebAppContext();
    context.setContextPath("/");
    context.setBaseResourceAsPath(dir.resolve("webapp"));
    context.setTempDirectory(Files.createDirectories(dir.resolve("tmp")).toFile());
    context.setThrowUnavailableOnStartupException(true);
    server.setHandler(context);
    server.start();
    try {
      return WebDefaults.check(context);
    } finally {
      server.stop();
    }
  }

}
