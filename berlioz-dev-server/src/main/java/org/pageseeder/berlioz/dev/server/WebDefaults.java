package org.pageseeder.berlioz.dev.server;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.jetty.ee8.servlet.DefaultServlet;
import org.eclipse.jetty.ee8.servlet.ServletHandler;
import org.eclipse.jetty.ee8.servlet.ServletHolder;
import org.eclipse.jetty.ee8.webapp.WebAppContext;
import org.eclipse.jetty.http.pathmap.MatchedResource;

/**
 * Checks the settings that Jetty's default descriptor ({@code webdefault-ee8.xml}) gives a started
 * web application against the ones recommended for Berlioz: no directory listings, welcome files
 * served by servlets, and JSP-like requests answered with 404, neither by Jetty's JSP servlet nor
 * by the default servlet (which would serve the source of such a file).
 *
 * <p>They are only reported, not changed: they come from the web application ({@code WEB-INF/web.xml}
 * or a web fragment such as Berlioz Kickstart's), so it behaves the same in production.
 */
final class WebDefaults {

  /** The prefix of the context parameters that override the init parameters of the default servlet. */
  static final String DEFAULT_SERVLET_PARAMETER = "org.eclipse.jetty.servlet.Default.";

  /** The extensions that {@code webdefault-ee8.xml} maps to its JSP servlet. */
  static final List<String> JSP_EXTENSIONS = List.of("jsp", "jspf", "jspx", "xsp", "JSP", "JSPF", "JSPX", "XSP");

  /** The name of the JSP servlet in {@code webdefault-ee8.xml}. */
  private static final String JSP_SERVLET = "jsp";

  /** The name of the default servlet in {@code webdefault-ee8.xml}. */
  private static final String DEFAULT_SERVLET = "default";

  /** The parameter of the default servlet that allows directory listings. */
  private static final String DIR_ALLOWED = "dirAllowed";

  /** The parameter of the default servlet that lets servlets serve welcome files. */
  private static final String WELCOME_SERVLETS = "welcomeServlets";

  private WebDefaults() {
  }

  /**
   * @return the warning to print (without the {@code [WARNING]} prefix of {@link Console#warn(String)}), or {@code null} if the settings are the recommended ones
   */
  static String check(WebAppContext context) {
    List<String> issues = new ArrayList<>();
    ServletHandler handler = context.getServletHandler();
    checkDefaultServlet(context, handler, issues);
    checkJspMappings(handler, issues);
    if (issues.isEmpty()) return null;
    StringBuilder warning = new StringBuilder("The web application keeps Jetty's defaults"
        + " (webdefault-ee8.xml) where Berlioz recommends otherwise; set them in WEB-INF/web.xml or use"
        + " Berlioz Kickstart, so production behaves the same:");
    for (String issue : issues) warning.append("\n  - ").append(issue);
    return warning.toString();
  }

  /** Checks the {@code dirAllowed} and {@code welcomeServlets} parameters of the default servlet. */
  private static void checkDefaultServlet(WebAppContext context, ServletHandler handler, List<String> issues) {
    ServletHolder defaultServlet = handler.getServlet(DEFAULT_SERVLET);
    // An application may replace the default servlet with its own: its parameters then mean something else
    if (defaultServlet == null || !DefaultServlet.class.getName().equals(defaultServlet.getClassName())) return;
    String dirAllowed = parameter(context, defaultServlet, DIR_ALLOWED);
    if (isTrue(dirAllowed, true)) {
      issues.add(Console.code(DIR_ALLOWED) + " is " + Console.code(display(dirAllowed, "true"))
          + ": directories without a welcome file are listed; set the context parameter "
          + Console.code(DEFAULT_SERVLET_PARAMETER + DIR_ALLOWED) + " to " + Console.code("false"));
    }
    String welcomeServlets = parameter(context, defaultServlet, WELCOME_SERVLETS);
    if (!"exact".equals(welcomeServlets) && !isTrue(welcomeServlets, false)) {
      issues.add(Console.code(WELCOME_SERVLETS) + " is " + Console.code(display(welcomeServlets, "false"))
          + ": welcome files served by a servlet (e.g. home.html) are not found; set the context parameter "
          + Console.code(DEFAULT_SERVLET_PARAMETER + WELCOME_SERVLETS) + " to " + Console.code("true"));
    }
  }

  /** Checks that JSP-like requests go neither to Jetty's JSP servlet nor to the default servlet. */
  private static void checkJspMappings(ServletHandler handler, List<String> issues) {
    List<String> jsp = new ArrayList<>();
    List<String> source = new ArrayList<>();
    for (String extension : JSP_EXTENSIONS) {
      MatchedResource<ServletHandler.MappedServlet> matched = handler.getMatchedServlet("/berlioz-dev." + extension);
      String servlet = matched != null ? matched.getResource().getServletHolder().getName() : null;
      if (JSP_SERVLET.equals(servlet)) {
        jsp.add(Console.code("*." + extension));
      } else if (DEFAULT_SERVLET.equals(servlet)) {
        source.add(Console.code("*." + extension));
      }
    }
    if (!jsp.isEmpty()) {
      issues.add(String.join(", ", jsp) + " go to Jetty's JSP servlet (without JSP support: 500 \"JSP support"
          + " not configured\"); map them to a servlet that returns 404");
    }
    if (!source.isEmpty()) {
      issues.add(String.join(", ", source) + " go to the default servlet, which serves the source of such a"
          + " file; map them to a servlet that returns 404");
    }
  }

  /** The value the default servlet sees: the context parameter wins over its own init parameter. */
  private static String parameter(WebAppContext context, ServletHolder holder, String name) {
    String value = context.getInitParameter(DEFAULT_SERVLET_PARAMETER + name);
    return value != null ? value : holder.getInitParameter(name);
  }

  /** As Jetty's {@code DefaultServlet} reads a boolean parameter. */
  static boolean isTrue(String value, boolean defaultValue) {
    if (value == null || value.isEmpty()) return defaultValue;
    char c = Character.toLowerCase(value.charAt(0));
    return c == 't' || c == 'y' || c == '1';
  }

  private static String display(String value, String defaultValue) {
    return value == null ? defaultValue : value;
  }

}
