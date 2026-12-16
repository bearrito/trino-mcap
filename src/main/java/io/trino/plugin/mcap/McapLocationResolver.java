package io.trino.plugin.mcap;

import com.google.inject.Inject;
import io.trino.filesystem.Location;
import io.trino.filesystem.local.LocalFileSystemConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;

import static io.trino.plugin.mcap.McapErrorCode.MCAP_FILESYSTEM_NOT_ENABLED;
import static io.trino.plugin.mcap.McapErrorCode.MCAP_INVALID_PATH;
import static java.util.Objects.requireNonNull;

/**
 * Converts the PATH argument of a table function to a Trino {@link Location}.
 *
 * <p>Plain absolute paths and {@code file:} URIs name a file on the Trino server, and must be
 * inside {@code local.location}. They need converting because Trino's local filesystem treats
 * every path as relative to {@code local.location}: with a root of {@code /data}, Trino reads
 * {@code file:///data/x.mcap} as {@code /data/data/x.mcap}.
 *
 * <p>{@code local:} locations are already relative to {@code local.location} and pass through,
 * as do all other locations, such as {@code s3://bucket/key}. For both kinds of local path,
 * symbolic links must not lead outside {@code local.location}.
 */
public class McapLocationResolver
{
    private final Optional<Path> localRoot;

    @Inject
    public McapLocationResolver(Optional<LocalFileSystemConfig> localConfig)
    {
        this.localRoot = requireNonNull(localConfig, "localConfig is null")
                .map(config -> config.getLocation().toAbsolutePath().normalize());
    }

    public Location resolve(String path)
    {
        Location location;
        try {
            location = Location.of(path);
        }
        catch (IllegalArgumentException e) {
            throw new McapException(MCAP_INVALID_PATH, "Invalid path '" + path + "': " + e.getMessage(), e);
        }

        Optional<String> scheme = location.scheme();
        boolean fileUri = scheme.isPresent() && scheme.get().equalsIgnoreCase("file");
        boolean localUri = scheme.isPresent() && scheme.get().equalsIgnoreCase("local");
        if ((fileUri || localUri) && location.host().isPresent()) {
            throw new McapException(MCAP_INVALID_PATH,
                    "Invalid path '" + path + "': " + scheme.get() + ": URIs with a host are not supported, use " + scheme.get() + ":///path/to/file");
        }
        if (scheme.isPresent() && !fileUri && !localUri) {
            return location;
        }

        Path root = localRoot.orElseThrow(() -> new McapException(MCAP_FILESYSTEM_NOT_ENABLED,
                "Cannot read " + path + ": local files are not enabled. "
                        + "Set fs.native-local.enabled=true and local.location in the catalog properties"));
        try {
            return resolveLocal(path, location.path(), localUri, root);
        }
        catch (InvalidPathException e) {
            // For example a NUL character, which Trino's Location accepts but the JDK does not
            throw new McapException(MCAP_INVALID_PATH, "Invalid path '" + path + "': " + e.getMessage(), e);
        }
    }

    private static Location resolveLocal(String path, String locationPath, boolean localUri, Path root)
    {
        Path realRoot = realPath(root);
        Path relative;
        if (localUri) {
            // Already relative to local.location
            relative = Path.of(locationPath).normalize();
            if (relative.isAbsolute() || relative.startsWith("..")) {
                throw new McapException(MCAP_INVALID_PATH, "Cannot read " + path + ": it is outside local.location (" + root + ")");
            }
        }
        else {
            // local.location may itself be a symbolic link, so accept paths under either spelling
            Path file = Path.of("/" + locationPath).normalize();
            if (file.startsWith(root)) {
                relative = root.relativize(file);
            }
            else if (file.startsWith(realRoot)) {
                relative = realRoot.relativize(file);
            }
            else {
                throw new McapException(MCAP_INVALID_PATH, "Cannot read " + path + ": it is outside local.location (" + root + ")");
            }
        }
        if (relative.toString().isEmpty()) {
            throw new McapException(MCAP_INVALID_PATH, "Cannot read " + path + ": it is the local.location directory, not a file");
        }
        return Location.of("local:///" + checkSymbolicLinks(path, realRoot, relative));
    }

    /**
     * The path checks above are textual. Trino's local filesystem follows symbolic links, so a
     * link inside local.location could otherwise expose any file the Trino server can read.
     *
     * <p>Returns the path to open, relative to local.location, with links already resolved, so
     * that replacing a checked directory by a link afterwards does not redirect the read. The
     * check and the open are still separate steps and Trino cannot open without following
     * links, so local.location must not be writable by untrusted users.
     */
    private static Path checkSymbolicLinks(String path, Path realRoot, Path relative)
    {
        Path target = realRoot.resolve(relative);
        if (!Files.exists(target)) {
            return relative; // reported as "File not found" when it is opened
        }
        Path realTarget = realPath(target);
        if (!realTarget.startsWith(realRoot)) {
            throw new McapException(MCAP_INVALID_PATH,
                    "Cannot read " + path + ": it is a symbolic link to a location outside local.location");
        }
        return realRoot.relativize(realTarget);
    }

    private static Path realPath(Path path)
    {
        try {
            return path.toRealPath();
        }
        catch (IOException e) {
            // Does not exist (yet): nothing to resolve
            return path;
        }
    }
}
