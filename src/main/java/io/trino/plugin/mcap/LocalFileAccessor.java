package io.trino.plugin.mcap;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class LocalFileAccessor
        implements FileAccessor
{
    @Override
    public InputStream openFile(String path)
            throws IOException
    {
        Path filePath = normalizePath(path);
        if (!Files.exists(filePath)) {
            throw new McapException("File not found: " + path);
        }
        if (!Files.isRegularFile(filePath)) {
            throw new McapException("Not a regular file: " + path);
        }
        if (!Files.isReadable(filePath)) {
            throw new McapException("Access denied: " + path);
        }
        return new FileInputStream(filePath.toFile());
    }

    @Override
    public long getFileSize(String path)
            throws IOException
    {
        Path filePath = normalizePath(path);
        if (!Files.exists(filePath)) {
            throw new McapException("File not found: " + path);
        }
        return Files.size(filePath);
    }

    @Override
    public boolean exists(String path)
    {
        try {
            Path filePath = normalizePath(path);
            return Files.exists(filePath) && Files.isRegularFile(filePath);
        }
        catch (Exception e) {
            return false;
        }
    }

    private Path normalizePath(String path)
    {
        // Remove file:// prefix if present
        String normalizedPath = path;
        if (normalizedPath.startsWith("file://")) {
            normalizedPath = normalizedPath.substring(7);
        }
        else if (normalizedPath.startsWith("file:")) {
            normalizedPath = normalizedPath.substring(5);
        }

        return Paths.get(normalizedPath);
    }
}
