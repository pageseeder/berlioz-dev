package org.pageseeder.berlioz.dev.server;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;

/**
 * Deletes the files the launcher generates, on every OS.
 *
 * <p>Unlike Jetty's {@code IO.delete}, it does not stop at the first file it cannot delete, and it
 * clears the read-only attribute that prevents deleting a file on Windows. A file still open by
 * another process (on Windows, an IDE or another server) can still not be deleted: callers then
 * work around the leftovers rather than fail.
 */
final class Cleanup {

  private Cleanup() {
  }

  /**
   * Deletes a file or a directory with its content, as far as possible.
   *
   * @return {@code true} if the path no longer exists
   */
  static boolean delete(Path path) {
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return true;
    try {
      Files.walkFileTree(path, new SimpleFileVisitor<>() {
        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
          deleteOne(file);
          return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException ex) {
          deleteOne(file);
          return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult postVisitDirectory(Path dir, IOException ex) {
          deleteOne(dir);
          return FileVisitResult.CONTINUE;
        }
      });
    } catch (IOException ex) {
      // reported by the result
    }
    return !Files.exists(path, LinkOption.NOFOLLOW_LINKS);
  }

  private static void deleteOne(Path path) {
    try {
      Files.deleteIfExists(path);
    } catch (IOException ex) {
      DosFileAttributeView dos = Files.getFileAttributeView(path, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
      if (dos == null) return;
      try {
        dos.setReadOnly(false);
        Files.deleteIfExists(path);
      } catch (IOException ignored) {
        // still in use: left for the caller to work around
      }
    }
  }

}
