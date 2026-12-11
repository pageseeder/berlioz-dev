package org.pageseeder.berlioz.dev.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.session.DefaultSessionCacheFactory;
import org.eclipse.jetty.session.FileSessionDataStoreFactory;

/**
 * Sessions saved in files so that they are kept across restarts, as Jetty's {@code session-store-file} module.
 *
 * <p>Session files hold session IDs and attributes (often credentials), so the directory is made
 * private to the user where the file system supports it. Sessions are written when they change
 * and when the server stops; one that can no longer be read (typically because the class of an
 * attribute has changed since) is deleted, so that the request simply gets a new session.
 * Attributes must be serializable: Jetty warns about those that are not and keeps the session in memory.
 */
final class Sessions {

  private static final Set<PosixFilePermission> PRIVATE = PosixFilePermissions.fromString("rwx------");

  private Sessions() {
  }

  /**
   * Saves the sessions of the server's web applications in the given directory, created if needed.
   *
   * @return the directory, as an absolute path
   */
  static Path store(Server server, Path directory) throws IOException {
    Path dir = directory.toAbsolutePath();
    Files.createDirectories(dir);
    makePrivate(dir);

    FileSessionDataStoreFactory store = new FileSessionDataStoreFactory();
    store.setStoreDir(dir.toFile());
    store.setDeleteUnrestorableFiles(true);
    server.addBean(store);

    DefaultSessionCacheFactory cache = new DefaultSessionCacheFactory();
    // Save the sessions in memory when the server stops, rather than invalidating them
    cache.setInvalidateOnShutdown(false);
    cache.setRemoveUnloadableSessions(true);
    server.addBean(cache);
    return dir;
  }

  /** Restricts the directory to its owner, when the file system has POSIX permissions. */
  static void makePrivate(Path dir) throws IOException {
    if (dir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      Files.setPosixFilePermissions(dir, PRIVATE);
    }
  }

}
