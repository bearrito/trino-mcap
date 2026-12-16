package io.trino.plugin.mcap;

import com.google.inject.Inject;
import io.trino.filesystem.Location;
import io.trino.filesystem.local.LocalFileSystemConfig;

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
            throw new McapException(MCAP_INVALID_PATH, "Invalid path '" + path + "': " + e.getMessage(), e);
        }

        boolean fileUri = location.scheme().isPresent() && location.scheme().get().equals("file");
        if (fileUri && location.host().isPresent()) {
            throw new McapException(MCAP_INVALID_PATH,
                    "Invalid path '" + path + "': file: URIs with a host are not supported, use file:///path/to/file");
        }
        if (location.scheme().isPresent() && !fileUri) {
            return location;
        }

        Path root = localRoot.orElseThrow(() -> new McapException(MCAP_FILESYSTEM_NOT_ENABLED,
                "Cannot read " + path + ": local files are not enabled. "
                        + "Set fs.native-local.enabled=true and local.location in the catalog properties"));
        Path file = Path.of("/" + location.path()).normalize();
        if (!file.startsWith(root)) {
            throw new McapException(MCAP_INVALID_PATH, "Cannot read " + path + ": it is outside local.location (" + root + ")");
        }
        if (file.equals(root)) {
            throw new McapException(MCAP_INVALID_PATH, "Cannot read " + path + ": it is the local.location directory, not a file");
        }
        return Location.of("local:///" + root.relativize(file));
    }
}
