package io.trino.plugin.mcap;

import io.trino.filesystem.local.LocalFileSystemConfig;
import io.trino.spi.ErrorType;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestMcapLocationResolver
{
    private static final McapLocationResolver RESOLVER = withRoot("/data");

    @Test
    void testServerPathsAreMadeRelativeToLocalLocation()
    {
        assertResolves(RESOLVER, "/data/logs/x.mcap", "local:///logs/x.mcap");
        assertResolves(RESOLVER, "file:///data/logs/x.mcap", "local:///logs/x.mcap");
        assertResolves(RESOLVER, "file:/data/logs/x.mcap", "local:///logs/x.mcap");
        assertResolves(RESOLVER, "/data/logs/../x.mcap", "local:///x.mcap");
        assertResolves(withRoot("/"), "/data/x.mcap", "local:///data/x.mcap");
    }

    @Test
    void testOtherLocationsAreUnchanged()
    {
        assertResolves(RESOLVER, "s3://bucket/a/../x.mcap", "s3://bucket/a/../x.mcap");
        assertResolves(RESOLVER, "local:///x.mcap", "local:///x.mcap");
    }

    @Test
    void testPathsOutsideLocalLocationAreRejected()
    {
        for (String path : new String[] {"/etc/x.mcap", "/data/../etc/x.mcap", "/database/x.mcap", "file:///etc/x.mcap"}) {
            assertThatThrownBy(() -> RESOLVER.resolve(path))
                    .as(path)
                    .isInstanceOf(McapException.class)
                    .hasMessageContaining("outside local.location (/data)");
        }
    }

    @Test
    void testLocalFilesNotEnabled()
    {
        McapLocationResolver resolver = new McapLocationResolver(Optional.empty());

        assertThatThrownBy(() -> resolver.resolve("/data/x.mcap"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("fs.native-local.enabled=true");
        assertResolves(resolver, "s3://bucket/x.mcap", "s3://bucket/x.mcap");
    }

    @Test
    void testInvalidPaths()
    {
        for (String path : new String[] {"", "relative/x.mcap"}) {
            assertThatThrownBy(() -> RESOLVER.resolve(path))
                    .as(path)
                    .isInstanceOf(McapException.class)
                    .hasMessageContaining("Invalid path");
        }
    }

    @Test
    void testLocalLocationItselfIsRejected()
    {
        for (String path : new String[] {"/data", "/data/", "file:///data", "/data/logs/.."}) {
            assertThatThrownBy(() -> RESOLVER.resolve(path))
                    .as(path)
                    .isInstanceOf(McapException.class)
                    .hasMessageContaining("is the local.location directory");
        }
    }

    @Test
    void testFileUriWithHostIsRejected()
    {
        for (String path : new String[] {"file://host/data/x.mcap", "file://localhost/data/x.mcap"}) {
            assertThatThrownBy(() -> RESOLVER.resolve(path))
                    .as(path)
                    .isInstanceOf(McapException.class)
                    .hasMessageContaining("file: URIs with a host are not supported");
        }
    }

    @Test
    void testErrorsAreUserErrors()
    {
        assertErrorCode(RESOLVER, "/etc/x.mcap", McapErrorCode.MCAP_INVALID_PATH);
        assertErrorCode(RESOLVER, "relative/x.mcap", McapErrorCode.MCAP_INVALID_PATH);
        assertErrorCode(new McapLocationResolver(Optional.empty()), "/data/x.mcap", McapErrorCode.MCAP_FILESYSTEM_NOT_ENABLED);
    }

    private static void assertErrorCode(McapLocationResolver resolver, String path, McapErrorCode expected)
    {
        assertThatThrownBy(() -> resolver.resolve(path))
                .as(path)
                .isInstanceOfSatisfying(McapException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(expected.toErrorCode());
                    assertThat(e.getErrorCode().getType()).isEqualTo(ErrorType.USER_ERROR);
                });
    }

    private static McapLocationResolver withRoot(String root)
    {
        return new McapLocationResolver(Optional.of(new LocalFileSystemConfig().setLocation(Path.of(root))));
    }

    private static void assertResolves(McapLocationResolver resolver, String path, String expected)
    {
        assertThat(resolver.resolve(path).toString()).isEqualTo(expected);
    }
}
