package io.trino.plugin.mcap;

import java.io.IOException;
import java.io.InputStream;

public interface FileAccessor
{
    InputStream openFile(String path) throws IOException;

    long getFileSize(String path) throws IOException;

    boolean exists(String path);
}
