package io.trino.plugin.mcap;

import java.io.IOException;
import java.io.InputStream;

import static java.util.Objects.requireNonNull;

/**
 * FileAccessor that routes to Local or S3 based on URI scheme.
 * Supports:
 * - s3://bucket/key - routes to S3FileAccessor
 * - file:// or absolute paths - routes to LocalFileAccessor
 */
public class CompositeFileAccessor
        implements FileAccessor
{
    private final LocalFileAccessor localAccessor;
    private final S3FileAccessor s3Accessor; // nullable if S3 not configured

    public CompositeFileAccessor(LocalFileAccessor localAccessor, S3FileAccessor s3Accessor)
    {
        this.localAccessor = requireNonNull(localAccessor, "localAccessor is null");
        this.s3Accessor = s3Accessor; // can be null
    }

    @Override
    public InputStream openFile(String path)
            throws IOException
    {
        return getAccessorForPath(path).openFile(path);
    }

    @Override
    public long getFileSize(String path)
            throws IOException
    {
        return getAccessorForPath(path).getFileSize(path);
    }

    @Override
    public boolean exists(String path)
    {
        return getAccessorForPath(path).exists(path);
    }

    private FileAccessor getAccessorForPath(String path)
    {
        if (isS3Path(path)) {
            if (s3Accessor == null) {
                throw new McapException(
                        "S3 is not configured. To use s3:// URIs, configure mcap.s3.endpoint in catalog properties.");
            }
            return s3Accessor;
        }
        return localAccessor;
    }

    private static boolean isS3Path(String path)
    {
        return path != null && path.startsWith("s3://");
    }

    /**
     * Whether S3 access is available.
     */
    public boolean isS3Configured()
    {
        return s3Accessor != null;
    }
}
