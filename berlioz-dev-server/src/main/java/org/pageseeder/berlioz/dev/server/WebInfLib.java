package org.pageseeder.berlioz.dev.server;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.eclipse.jetty.util.IO;

/**
 * Lays out the jars of the web application classpath in a {@code WEB-INF/lib} directory, which
 * Jetty combines with the web application directory, so that they are where they are in the WAR.
 *
 * <p>Jetty loads them from there like the WAR's libraries, and the web application finds them with
 * {@code ServletContext.getResourcePaths("/WEB-INF/lib/")} (as Berlioz's {@code ListLibraries}
 * does), which it would not if they were only added to the class loader.
 *
 * <p>The jars are hard-linked when possible, otherwise copied; the directory is emptied first.
 * Directories (such as compiled classes) remain on the extra classpath. A jar whose file name is
 * already taken (ignoring case) is left out with a warning, as in the WAR, where {@code WEB-INF/lib} holds only one
 * file per name: it must not go on the extra classpath, which Jetty searches before
 * {@code WEB-INF/lib}, or it would shadow the first one.
 */
final class WebInfLib {

  /** The directory to combine with the web application directory (containing {@code WEB-INF/lib}). */
  private final Path root;

  /** The jars laid out in {@code WEB-INF/lib}. */
  private final List<Path> jars;

  /** The classpath entries that are not in {@code WEB-INF/lib}. */
  private final List<String> extraClasspath;

  private WebInfLib(Path root, List<Path> jars, List<String> extraClasspath) {
    this.root = root;
    this.jars = List.copyOf(jars);
    this.extraClasspath = List.copyOf(extraClasspath);
  }

  /**
   * Lays out the jars of the classpath in {@code root/WEB-INF/lib}.
   *
   * @param root      The directory to empty and fill.
   * @param classpath The classpath entries (missing ones are skipped).
   *
   * @return the jars laid out and the remaining entries.
   */
  static WebInfLib create(Path root, List<String> classpath) throws IOException {
    Path dir = root.toAbsolutePath().normalize();
    if (Files.exists(dir) && !IO.delete(dir)) {
      throw new IOException("Unable to empty the WEB-INF/lib directory " + dir);
    }
    Path lib = dir.resolve("WEB-INF").resolve("lib");
    Files.createDirectories(lib);
    List<Path> jars = new ArrayList<>();
    List<String> extra = new ArrayList<>();
    Set<String> names = new HashSet<>();
    List<String> duplicates = new ArrayList<>();
    for (String entry : classpath) {
      if (entry.isBlank()) continue;
      Path path = Path.of(entry);
      if (!Files.exists(path)) continue;
      String name = path.getFileName().toString();
      // names are compared ignoring case, as file names are on macOS and Windows by default
      String key = name.toLowerCase(Locale.ROOT);
      if (Files.isRegularFile(path) && key.endsWith(".jar")) {
        if (names.add(key)) {
          Path target = lib.resolve(name);
          link(path, target);
          jars.add(target);
        } else {
          duplicates.add(entry);
        }
        continue;
      }
      extra.add(entry);
    }
    if (!duplicates.isEmpty()) {
      System.err.println("[WARNING] Libraries with the same file name as another one, left out of the classpath: "
          + String.join(", ", duplicates));
    }
    return new WebInfLib(dir, jars, extra);
  }

  /** Converts a platform classpath to a list of entries. */
  static List<String> split(String classpath) {
    return List.of(classpath.split(File.pathSeparator));
  }

  private static void link(Path source, Path target) throws IOException {
    try {
      Files.createLink(target, source);
    } catch (IOException | UnsupportedOperationException ex) {
      // e.g. on another file system
      Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
    }
  }

  /** @return the directory containing {@code WEB-INF/lib}. */
  Path root() {
    return this.root;
  }

  /** @return the jars laid out in {@code WEB-INF/lib}. */
  List<Path> jars() {
    return this.jars;
  }

  /** @return the classpath entries that are not in {@code WEB-INF/lib}, in order. */
  List<String> extraClasspath() {
    return this.extraClasspath;
  }

}
