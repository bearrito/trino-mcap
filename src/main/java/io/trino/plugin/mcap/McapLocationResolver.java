package io.trino.plugin.mcap;

import com.google.inject.Inject;
import io.trino.filesystem.Location;
import io.trino.filesystem.local.LocalFileSystemConfig;

import java.nio.file.Path;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * Converts the PATH argument of a table function to a Trino {@link Location}.
 *
 * <p>Plain absolute paths and {@code file:} URIs name a file on the Trino server, and must be
 * inside {@code local.location}. They need converting because Trino's local filesystem treats
 * every path as relative to {@code local.location}: with a root of {@code /data}, Trino reads
 * {@code file:///data/x.mcap} as {@code /data/data/x.mcap}.
 *
 * <p>All other locations, such as {@code s3://bucket/key}, are passed through unchanged.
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
            throw new McapException("Invalid path '" + path + "': " + e.getMessage(), e);
        }

        boolean serverPath = location.scheme().isEmpty()
                || (location.scheme().get().equals("file") && location.host().isEmpty());
        if (!serverPath) {
            return location;
        }

        Path root = localRoot.orElseThrow(() -> new McapException(
                "Cannot read " + path + ": local files are not enabled. "
                        + "Set fs.native-local.enabled=true and local.location in the catalog properties"));
        Path file = Path.of("/" + location.path()).normalize();
        if (!file.startsWith(root)) {
            throw new McapException("Cannot read " + path + ": it is outside local.location (" + root + ")");
        }
        return Location.of("local:///" + root.relativize(file));
    }
}
