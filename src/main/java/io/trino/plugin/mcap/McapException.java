package io.trino.plugin.mcap;

import io.trino.spi.TrinoException;

public class McapException
        extends TrinoException
{
    public McapException(McapErrorCode errorCode, String message)
    {
        super(errorCode, message);
    }

    public McapException(McapErrorCode errorCode, String message, Throwable cause)
    {
        super(errorCode, message, cause);
    }
}
