package io.trino.plugin.mcap;

public class McapException
        extends RuntimeException
{
    public McapException(String message)
    {
        super(message);
    }

    public McapException(String message, Throwable cause)
    {
        super(message, cause);
    }
}
