package org.pageseeder.berlioz.dev.server;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Lays out the jars of the web application classpath in a {@code WEB-INF/lib} directory, which
 * Jetty combines with the web application directory, so that they are where they are in the WAR.
 *
 * <p>Jetty loads them from there like the WAR's libraries, in the same order (by file name), and
 * the web application finds them with {@code ServletContext.getResourcePaths("/WEB-INF/lib/")}
 * (as Berlioz's {@code ListLibraries} does), which it would not if they were only added to the
 * class loader. Directories (such as compiled classes) remain on the extra classpath.
 *
 * <p>What would make the WAR differ, or depend on chance, is reported as warnings explaining what
 * to do: a jar whose file name is already taken, ignoring case, by another jar or by a jar of the
 * web application's own {@code WEB-INF/lib} (the WAR holds one file per name: the jar is left out,
 * and not put on the extra classpath, which Jetty searches first), and jars with classes in common.
 *
 * <p>The jars are hard-linked when possible, otherwise copied, in a directory emptied at each
 * start. If it cannot be emptied (on Windows, a jar may still be open in another process), a new
 * directory is used in {@code <directory>-fallback}, which is emptied at a later start.
 */
final class WebInfLib {

  /** How many pairs of jars with classes in common are listed. */
  private static final int MAX_OVERLAPS = 10;

  /** The directory to combine with the web application directory (containing {@code WEB-INF/lib}). */
  private final Path root;

  /** The jars laid out in {@code WEB-INF/lib}. */
  private final List<Path> jars;

  /** The classpath entries that are not in {@code WEB-INF/lib}. */
  private final List<String> extraClasspath;

  /** What may make the web application behave differently from the WAR, and what to do about it. */
  private final List<String> warnings;

  private WebInfLib(Path root, List<Path> jars, List<String> extraClasspath, List<String> warnings) {
    this.root = root;
    this.jars = List.copyOf(jars);
    this.extraClasspath = List.copyOf(extraClasspath);
    this.warnings = List.copyOf(warnings);
  }

  /**
   * Lays out the jars of the classpath in {@code root/WEB-INF/lib}.
   *
   * @param root      The directory to empty and fill.
   * @param classpath The classpath entries (missing ones are skipped).
   * @param webapp    The web application directory, whose own {@code WEB-INF/lib} wins (may be {@code null}).
   *
   * @return the jars laid out, the remaining entries and the warnings.
   */
  static WebInfLib create(Path root, List<String> classpath, Path webapp) throws IOException {
    List<String> warnings = new ArrayList<>();
    Path dir = freshDirectory(root.toAbsolutePath().normalize(), warnings);
    Path lib = dir.resolve("WEB-INF").resolve("lib");
    Files.createDirectories(lib);

    // The jars of the web application itself come first: Jetty's combined resource lists them over ours
    Map<String, String> taken = new HashMap<>();
    List<Path> ownJars = webapp == null ? List.of() : jarsIn(webapp.resolve("WEB-INF").resolve("lib"));
    for (Path own : ownJars) taken.put(key(own), "the web application's own " + own);

    List<Path> jars = new ArrayList<>();
    List<String> extra = new ArrayList<>();
    List<String> sameName = new ArrayList<>();
    for (String entry : classpath) {
      Path path = existingPath(entry);
      if (path == null) continue;
      if (!isJar(path)) {
        extra.add(entry);
      } else {
        String other = taken.putIfAbsent(key(path), entry);
        if (other == null) {
          Path target = lib.resolve(path.getFileName().toString());
          link(path, target);
          jars.add(target);
        } else {
          sameName.add("  " + entry + "\n    (same name as " + other + ")");
        }
      }
    }
    if (!sameName.isEmpty()) {
      warnings.add("Libraries left out of WEB-INF/lib, because another jar has the same file name (ignoring case):\n"
          + String.join("\n", sameName) + "\n"
          + "  WEB-INF/lib holds one file per name, so the WAR can only have one of them (Gradle's war task fails"
          + " on duplicates unless a duplicatesStrategy is set), and the classes found only in the other one are"
          + " missing. Exclude one of the dependencies, or remove the jar from the web application directory.");
    }
    List<Path> all = new ArrayList<>(ownJars);
    all.addAll(jars);
    String overlaps = overlaps(all);
    if (overlaps != null) warnings.add(overlaps);
    return new WebInfLib(dir, jars, extra, warnings);
  }

  /** Converts a platform classpath to a list of entries. */
  static List<String> split(String classpath) {
    return List.of(classpath.split(File.pathSeparator));
  }

  /** The path of a classpath entry, or {@code null} if it is blank or does not exist. */
  private static Path existingPath(String entry) {
    if (entry.isBlank()) return null;
    Path path = Path.of(entry);
    return Files.exists(path) ? path : null;
  }

  /**
   * Empties the directory, or picks a new one beside it if it cannot be emptied, removing the
   * leftovers of earlier starts when possible.
   */
  private static Path freshDirectory(Path dir, List<String> warnings) throws IOException {
    Path fallback = dir.resolveSibling(dir.getFileName() + "-fallback");
    if (Files.isDirectory(fallback)) {
      try (DirectoryStream<Path> leftovers = Files.newDirectoryStream(fallback)) {
        for (Path leftover : leftovers) Cleanup.delete(leftover);
      }
    }
    if (Cleanup.delete(dir)) return dir;
    Path fresh = fallback.resolve(Long.toString(System.currentTimeMillis()));
    warnings.add("Unable to empty " + dir + ": a file in it is probably still open in another process"
        + " (on Windows, an IDE or a server still running). Using " + fresh + " instead; the old directory"
        + " is removed at a later start, once released.");
    return fresh;
  }

  private static List<Path> jarsIn(Path dir) throws IOException {
    List<Path> jars = new ArrayList<>();
    if (!Files.isDirectory(dir)) return jars;
    try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
      for (Path file : files) {
        if (isJar(file)) jars.add(file);
      }
    }
    jars.sort(null);
    return jars;
  }

  private static boolean isJar(Path path) {
    return Files.isRegularFile(path) && key(path).endsWith(".jar");
  }

  /** Names are compared ignoring case, as file names are on macOS and Windows by default. */
  private static String key(Path path) {
    return path.getFileName().toString().toLowerCase(Locale.ROOT);
  }

  private static void link(Path source, Path target) throws IOException {
    try {
      Files.createLink(target, source);
    } catch (IOException | UnsupportedOperationException ex) {
      // e.g. on another file system; without the attributes, so that a read-only flag does not prevent deleting it
      Files.copy(source, target);
    }
  }

  /**
   * Finds the jars with classes in common, which make the web application depend on the order
   * in which they are loaded.
   *
   * @return the warning, or {@code null} if there are none
   */
  static String overlaps(List<Path> jars) {
    Map<String, Path> owners = new HashMap<>();
    // "first\nsecond" -> [count, example]
    Map<String, Object[]> pairs = new LinkedHashMap<>();
    for (Path jar : jars) {
      try (ZipFile zip = new ZipFile(jar.toFile())) {
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
          addOverlap(entries.nextElement().getName(), jar, owners, pairs);
        }
      } catch (IOException ex) {
        // not a valid jar: Jetty reports it
      }
    }
    return pairs.isEmpty() ? null : overlapsWarning(pairs);
  }

  /** Records the class entry for the jar, counting it for the pair if another jar has it already. */
  private static void addOverlap(String name, Path jar, Map<String, Path> owners, Map<String, Object[]> pairs) {
    if (!name.endsWith(".class") || name.startsWith("META-INF/") || name.endsWith("module-info.class")) return;
    Path owner = owners.putIfAbsent(name, jar);
    if (owner == null || owner.equals(jar)) return;
    Object[] pair = pairs.computeIfAbsent(owner.getFileName() + "\n" + jar.getFileName(),
        k -> new Object[] {0, name.substring(0, name.length() - 6).replace('/', '.')});
    pair[0] = (Integer) pair[0] + 1;
  }

  private static String overlapsWarning(Map<String, Object[]> pairs) {
    StringBuilder warning = new StringBuilder("Libraries with classes in common:\n");
    pairs.entrySet().stream().limit(MAX_OVERLAPS).forEach(pair -> {
      String[] names = pair.getKey().split("\n");
      int count = (Integer) pair.getValue()[0];
      warning.append("  ").append(Console.code(names[0])).append(" and ").append(Console.code(names[1]))
          .append(": ").append(count).append(count == 1 ? " class: " : " classes, e.g. ")
          .append(Console.code(pair.getValue()[1])).append('\n');
    });
    if (pairs.size() > MAX_OVERLAPS) {
      warning.append("  and ").append(pairs.size() - MAX_OVERLAPS).append(" more pairs\n");
    }
    warning.append("  Which copy is used depends on the order Jetty loads the jars in (by file name, as in")
        .append(" production), so it can change when a version changes. Unless they are meant to overlap,")
        .append(" exclude one of the dependencies.");
    return warning.toString();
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

  /** @return what may make the web application behave differently from the WAR, and what to do. */
  List<String> warnings() {
    return this.warnings;
  }

}
