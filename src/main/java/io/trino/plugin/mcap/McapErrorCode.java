package io.trino.plugin.mcap;

import io.trino.spi.ErrorCode;
import io.trino.spi.ErrorCodeSupplier;
import io.trino.spi.ErrorType;

import static io.trino.spi.ErrorType.EXTERNAL;
import static io.trino.spi.ErrorType.USER_ERROR;

/**
 * Error codes for the MCAP connector. Problems with what the user asked for (a missing file,
 * a disallowed path, a file that is not valid MCAP) are user errors, so Trino reports them as
 * such and does not retry them; failures of the storage itself are external errors.
 */
public enum McapErrorCode
        implements ErrorCodeSupplier
{
    MCAP_FILE_NOT_FOUND(0, USER_ERROR),
    MCAP_INVALID_PATH(1, USER_ERROR),
    MCAP_FILESYSTEM_NOT_ENABLED(2, USER_ERROR),
    MCAP_CORRUPT_FILE(3, USER_ERROR),
    MCAP_FILESYSTEM_ERROR(4, EXTERNAL),
    MCAP_UNSUPPORTED_FILE(5, USER_ERROR);

    private final ErrorCode errorCode;

    McapErrorCode(int code, ErrorType type)
    {
        errorCode = new ErrorCode(code + 0x0710_0000, name(), type);
    }

    @Override
    public ErrorCode toErrorCode()
    {
        return errorCode;
    }
}
