package io.trino.plugin.mcap;

import io.trino.filesystem.Location;
import io.trino.filesystem.TrinoInput;
import io.trino.filesystem.TrinoInputFile;
import io.trino.filesystem.TrinoInputStream;

import java.io.IOException;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Wraps an input file to record how it is read: inputs and streams opened and closed, and bytes read.
 */
class TrackingInputFile
        implements TrinoInputFile
{
    final AtomicInteger opened = new AtomicInteger();
    final AtomicInteger closed = new AtomicInteger();
    final AtomicInteger streamsOpened = new AtomicInteger();
    final AtomicLong bytesRead = new AtomicLong();

    private final TrinoInputFile delegate;

    TrackingInputFile(TrinoInputFile delegate)
    {
        this.delegate = delegate;
    }

    @Override
    public TrinoInput newInput()
            throws IOException
    {
        TrinoInput input = delegate.newInput();
        opened.incrementAndGet();
        return new TrinoInput()
        {
            @Override
            public void readFully(long position, byte[] buffer, int offset, int length)
                    throws IOException
            {
                bytesRead.addAndGet(length);
                input.readFully(position, buffer, offset, length);
            }

            @Override
            public int readTail(byte[] buffer, int offset, int length)
                    throws IOException
            {
                int read = input.readTail(buffer, offset, length);
                bytesRead.addAndGet(read);
                return read;
            }

            @Override
            public void close()
                    throws IOException
            {
                closed.incrementAndGet();
                input.close();
            }
        };
    }

    @Override
    public TrinoInputStream newStream()
            throws IOException
    {
        TrinoInputStream stream = delegate.newStream();
        opened.incrementAndGet();
        streamsOpened.incrementAndGet();
        return new TrinoInputStream()
        {
            @Override
            public long getPosition()
                    throws IOException
            {
                return stream.getPosition();
            }

            @Override
            public void seek(long position)
                    throws IOException
            {
                stream.seek(position);
            }

            @Override
            public int read()
                    throws IOException
            {
                int value = stream.read();
                if (value >= 0) {
                    bytesRead.incrementAndGet();
                }
                return value;
            }

            @Override
            public int read(byte[] buffer, int offset, int length)
                    throws IOException
            {
                int read = stream.read(buffer, offset, length);
                if (read > 0) {
                    bytesRead.addAndGet(read);
                }
                return read;
            }

            @Override
            public long skip(long count)
                    throws IOException
            {
                // Skipped bytes are not counted as read
                return stream.skip(count);
            }

            @Override
            public void close()
                    throws IOException
            {
                closed.incrementAndGet();
                stream.close();
            }
        };
    }

    @Override
    public long length()
            throws IOException
    {
        return delegate.length();
    }

    @Override
    public Instant lastModified()
            throws IOException
    {
        return delegate.lastModified();
    }

    @Override
    public boolean exists()
            throws IOException
    {
        return delegate.exists();
    }

    @Override
    public Location location()
    {
        return delegate.location();
    }
}
