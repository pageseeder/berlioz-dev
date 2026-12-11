package org.pageseeder.berlioz.dev.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import org.eclipse.jetty.util.resource.Resource;
import org.eclipse.jetty.util.resource.ResourceFactory;
import org.junit.jupiter.api.Test;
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
        dir.resolve("missing.jar").toString(), b.toString(), duplicate.toString()));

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

    WebInfLib lib = WebInfLib.create(root, List.of(upper.toString(), lower.toString()));

    Path jar = root.resolve("WEB-INF/lib/Lib-A-1.0.jar");
    assertEquals(List.of(jar), lib.jars());
    assertEquals("upper", Files.readString(jar));
    assertEquals(List.of(), lib.extraClasspath());
  }

  @Test
  void leavesTheSourceJarsInPlaceWhenEmptied() throws IOException {
    Path a = write(dir.resolve("repo/lib-a-1.0.jar"), "a");
    Path root = dir.resolve("webinf-lib");
    WebInfLib.create(root, List.of(a.toString()));

    WebInfLib.create(root, List.of());

    assertEquals("a", Files.readString(a));
    assertFalse(Files.exists(root.resolve("WEB-INF/lib/lib-a-1.0.jar")));
  }

  @Test
  void combinesWithTheWebInfLibOfTheWebapp() throws IOException {
    Path webapp = dir.resolve("webapp");
    write(webapp.resolve("WEB-INF/web.xml"), "<web-app/>");
    write(webapp.resolve("WEB-INF/lib/own-1.0.jar"), "own");
    Path a = write(dir.resolve("repo/lib-a-1.0.jar"), "a");
    WebInfLib lib = WebInfLib.create(dir.resolve("webinf-lib"), List.of(a.toString()));

    try (ResourceFactory.Closeable factory = ResourceFactory.closeable()) {
      Resource base = ResourceFactory.combine(factory.newResource(webapp), factory.newResource(lib.root()));
      List<String> names = base.resolve("WEB-INF/lib/").list().stream()
          .map(Resource::getFileName).sorted().collect(Collectors.toList());
      assertEquals(List.of("lib-a-1.0.jar", "own-1.0.jar"), names);
      assertTrue(base.resolve("WEB-INF/web.xml").exists());
    }
  }

  private static Path write(Path file, String content) throws IOException {
    Files.createDirectories(file.getParent());
    return Files.writeString(file, content);
  }

}
