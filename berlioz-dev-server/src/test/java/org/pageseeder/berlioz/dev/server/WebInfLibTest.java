package org.pageseeder.berlioz.dev.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.eclipse.jetty.util.resource.Resource;
import org.eclipse.jetty.util.resource.ResourceFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class WebInfLibTest {

  @TempDir
  Path dir;

  @Test
  void laysOutJarsLeavesOutDuplicatesAndKeepsDirectoriesOnTheExtraClasspath() throws IOException {
    Path classes = Files.createDirectories(dir.resolve("classes"));
    Path a = write(dir.resolve("repo/a/lib-a-1.0.jar"), "a");
    Path b = write(dir.resolve("repo/b/lib-b-2.0.jar"), "b");
    Path duplicate = write(dir.resolve("repo/other/lib-a-1.0.jar"), "other");
    Path root = dir.resolve("webinf-lib");
    write(root.resolve("WEB-INF/lib/stale-0.1.jar"), "stale");

    WebInfLib lib = WebInfLib.create(root, List.of(classes.toString(), a.toString(), "",
        dir.resolve("missing.jar").toString(), b.toString(), duplicate.toString()), null);

    Path libDir = root.resolve("WEB-INF/lib");
    assertEquals(List.of(libDir.resolve("lib-a-1.0.jar"), libDir.resolve("lib-b-2.0.jar")), lib.jars());
    assertEquals("a", Files.readString(libDir.resolve("lib-a-1.0.jar")));
    assertEquals("b", Files.readString(libDir.resolve("lib-b-2.0.jar")));
    assertFalse(Files.exists(libDir.resolve("stale-0.1.jar")));
    assertEquals(List.of(classes.toString()), lib.extraClasspath());
  }

  @Test
  void leavesOutJarsWhoseNameDiffersOnlyByCase() throws IOException {
    Path upper = write(dir.resolve("repo/a/Lib-A-1.0.jar"), "upper");
    Path lower = write(dir.resolve("repo/b/lib-a-1.0.jar"), "lower");
    Path root = dir.resolve("webinf-lib");

    WebInfLib lib = WebInfLib.create(root, List.of(upper.toString(), lower.toString()), null);

    Path jar = root.resolve("WEB-INF/lib/Lib-A-1.0.jar");
    assertEquals(List.of(jar), lib.jars());
    assertEquals("upper", Files.readString(jar));
    assertEquals(List.of(), lib.extraClasspath());
  }

  @Test
  void leavesTheSourceJarsInPlaceWhenEmptied() throws IOException {
    Path a = write(dir.resolve("repo/lib-a-1.0.jar"), "a");
    Path root = dir.resolve("webinf-lib");
    WebInfLib.create(root, List.of(a.toString()), null);

    WebInfLib.create(root, List.of(), null);

    assertEquals("a", Files.readString(a));
    assertFalse(Files.exists(root.resolve("WEB-INF/lib/lib-a-1.0.jar")));
  }

  @Test
  void combinesWithTheWebInfLibOfTheWebapp() throws IOException {
    Path webapp = dir.resolve("webapp");
    write(webapp.resolve("WEB-INF/web.xml"), "<web-app/>");
    write(webapp.resolve("WEB-INF/lib/own-1.0.jar"), "own");
    Path a = write(dir.resolve("repo/lib-a-1.0.jar"), "a");
    WebInfLib lib = WebInfLib.create(dir.resolve("webinf-lib"), List.of(a.toString()), null);

    try (ResourceFactory.Closeable factory = ResourceFactory.closeable()) {
      Resource base = ResourceFactory.combine(factory.newResource(webapp), factory.newResource(lib.root()));
      List<String> names = base.resolve("WEB-INF/lib/").list().stream()
          .map(Resource::getFileName).sorted().collect(Collectors.toList());
      assertEquals(List.of("lib-a-1.0.jar", "own-1.0.jar"), names);
      assertTrue(base.resolve("WEB-INF/web.xml").exists());
    }
  }

  @Test
  void warnsAboutLeftOutJars() throws IOException {
    Path a = write(dir.resolve("repo/a/lib-a-1.0.jar"), "a");
    Path duplicate = write(dir.resolve("repo/other/lib-a-1.0.jar"), "other");

    WebInfLib lib = WebInfLib.create(dir.resolve("webinf-lib"), List.of(a.toString(), duplicate.toString()), null);

    assertEquals(1, lib.warnings().size(), lib.warnings().toString());
    String warning = lib.warnings().get(0);
    assertTrue(warning.contains(duplicate.toString()), warning);
    assertTrue(warning.contains("same name as " + a), warning);
    assertTrue(warning.contains("Exclude one of the dependencies"), warning);
  }

  @Test
  void leavesOutJarsNamedLikeOneOfTheWebappAndWarns() throws IOException {
    Path webapp = dir.resolve("webapp");
    Path own = write(webapp.resolve("WEB-INF/lib/lib-a-1.0.jar"), "own");
    Path a = write(dir.resolve("repo/LIB-A-1.0.jar"), "a");
    Path b = write(dir.resolve("repo/lib-b-1.0.jar"), "b");

    WebInfLib lib = WebInfLib.create(dir.resolve("webinf-lib"), List.of(a.toString(), b.toString()), webapp);

    assertEquals(List.of(dir.resolve("webinf-lib/WEB-INF/lib/lib-b-1.0.jar")), lib.jars());
    assertEquals(List.of(), lib.extraClasspath());
    assertEquals(1, lib.warnings().size(), lib.warnings().toString());
    assertTrue(lib.warnings().get(0).contains("the web application's own " + own), lib.warnings().get(0));
  }

  @Test
  void warnsAboutJarsWithClassesInCommon() throws IOException {
    Path webapp = dir.resolve("webapp");
    jar(webapp.resolve("WEB-INF/lib/own-1.0.jar"), "org/own/Own.class", "org/shared/Logger.class");
    Path a = jar(dir.resolve("repo/a-1.0.jar"), "org/shared/Logger.class", "org/shared/Factory.class",
        "module-info.class", "META-INF/versions/11/org/a/A.class");
    Path b = jar(dir.resolve("repo/b-1.0.jar"), "org/shared/Factory.class", "module-info.class",
        "META-INF/versions/11/org/a/A.class");
    Path c = jar(dir.resolve("repo/c-1.0.jar"), "org/c/C.class");

    WebInfLib lib = WebInfLib.create(dir.resolve("webinf-lib"),
        List.of(a.toString(), b.toString(), c.toString()), webapp);

    assertEquals(1, lib.warnings().size(), lib.warnings().toString());
    String warning = lib.warnings().get(0);
    assertTrue(warning.contains("own-1.0.jar and a-1.0.jar: 1 class: org.shared.Logger"), warning);
    assertTrue(warning.contains("a-1.0.jar and b-1.0.jar: 1 class: org.shared.Factory"), warning);
    assertFalse(warning.contains("c-1.0.jar"), warning);
    assertFalse(warning.contains("module-info"), warning);
  }

  @Test
  void noWarningsForDistinctJars() throws IOException {
    Path a = jar(dir.resolve("repo/a-1.0.jar"), "org/a/A.class");
    Path b = jar(dir.resolve("repo/b-1.0.jar"), "org/b/B.class");

    WebInfLib lib = WebInfLib.create(dir.resolve("webinf-lib"), List.of(a.toString(), b.toString()), null);

    assertEquals(List.of(), lib.warnings());
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void usesANewDirectoryWhenTheOldOneCannotBeEmptiedThenRemovesIt() throws IOException {
    Path a = write(dir.resolve("repo/lib-a-1.0.jar"), "a");
    Path root = dir.resolve("webinf-lib");
    WebInfLib.create(root, List.of(a.toString()), null);
    // As if a jar were still open on Windows
    Path locked = root.resolve("WEB-INF/lib");
    Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("r-xr-xr-x"));
    WebInfLib lib;
    try {
      lib = WebInfLib.create(root, List.of(a.toString()), null);
    } finally {
      Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwxr-xr-x"));
    }

    assertEquals(dir.resolve("webinf-lib-fallback"), lib.root().getParent());
    assertEquals("a", Files.readString(lib.root().resolve("WEB-INF/lib/lib-a-1.0.jar")));
    assertTrue(lib.warnings().get(0).startsWith("Unable to empty " + root), lib.warnings().toString());

    WebInfLib next = WebInfLib.create(root, List.of(a.toString()), null);
    assertEquals(root, next.root());
    assertFalse(Files.exists(lib.root()));
    assertEquals(List.of(), next.warnings());
  }

  @Test
  void deletesReadOnlyFiles() throws IOException {
    Path root = dir.resolve("webinf-lib");
    Path stale = write(root.resolve("WEB-INF/lib/stale-0.1.jar"), "stale");
    assertTrue(stale.toFile().setReadOnly());

    WebInfLib lib = WebInfLib.create(root, List.of(), null);

    assertEquals(root, lib.root());
    assertFalse(Files.exists(stale));
  }

  private static Path jar(Path file, String... entries) throws IOException {
    Files.createDirectories(file.getParent());
    try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
      for (String entry : entries) {
        zip.putNextEntry(new ZipEntry(entry));
        zip.write(1);
        zip.closeEntry();
      }
    }
    return file;
  }

  private static Path write(Path file, String content) throws IOException {
    Files.createDirectories(file.getParent());
    return Files.writeString(file, content);
  }

}
