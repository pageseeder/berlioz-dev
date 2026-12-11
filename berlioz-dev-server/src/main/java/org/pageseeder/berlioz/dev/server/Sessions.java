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
 * private to the user where the file system has POSIX permissions (not on Windows), which also
 * makes it writable again for its owner; if that fails, the server warns and starts anyway.
 *
 * <p>Sessions are written when they change and when the server stops; one that can no longer be
 * read (typically because the class of an attribute has changed since) is deleted, so that the
 * request simply gets a new session. Attributes must be serializable: Jetty warns about those that
 * are not and keeps the session in memory.
 *
 * <p>A file in place of the directory is replaced. If the directory still cannot be used (for
 * example, it belongs to another user), sessions are kept in memory only, with a warning, rather
 * than preventing the server from starting. A directory is never deleted, as it may hold files
 * that are not sessions.
 */
final class Sessions {

  private static final Set<PosixFilePermission> PRIVATE = PosixFilePermissions.fromString("rwx------");

  private Sessions() {
  }

  /**
   * Saves the sessions of the server's web applications in the given directory, created if needed.
   *
   * @return the directory, as an absolute path, or {@code null} if sessions are kept in memory only
   */
  static Path store(Server server, Path directory) {
    Path dir = directory.toAbsolutePath();
    try {
      if (Files.exists(dir) && !Files.isDirectory(dir)) Files.delete(dir);
      Files.createDirectories(dir);
      String notPrivate = makePrivate(dir);
      if (!Files.isWritable(dir)) throw new IOException(notPrivate != null ? notPrivate : "not writable");
      if (notPrivate != null) {
        System.err.println("[WARNING] Unable to make " + dir + " private to your user (" + notPrivate + "): other"
            + " users of this machine may be able to read the saved sessions. Check the directory's owner"
            + " and permissions, or ignore this on a single-user machine.");
      }
    } catch (IOException ex) {
      System.err.println("[WARNING] Unable to save sessions in " + dir + " (" + ex + "): they are kept"
          + " in memory only, until the server stops. Delete the directory, or check its permissions, then restart.");
      return null;
    }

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

  /**
   * Restricts the directory to its owner, when the file system has POSIX permissions.
   *
   * @return why it could not be done, or {@code null}
   */
  private static String makePrivate(Path dir) {
    if (!dir.getFileSystem().supportedFileAttributeViews().contains("posix")) return null;
    try {
      Files.setPosixFilePermissions(dir, PRIVATE);
      return null;
    } catch (IOException | UnsupportedOperationException ex) {
      return ex.toString();
    }
  }

}
