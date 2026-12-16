package io.trino.plugin.mcap;

import io.trino.filesystem.local.LocalFileSystemConfig;
import io.trino.spi.ErrorType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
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
                    .hasMessageContaining("URIs with a host are not supported");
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

    @Test
    void testSymbolicLinksMustStayInsideLocalLocation(@TempDir Path tempDir)
            throws IOException
    {
        Path root = Files.createDirectory(tempDir.resolve("root"));
        Path outside = Files.createDirectory(tempDir.resolve("outside"));
        Files.writeString(outside.resolve("secret.mcap"), "secret");
        Files.createDirectory(root.resolve("sub"));
        Files.writeString(root.resolve("sub/x.mcap"), "x");
        Files.createSymbolicLink(root.resolve("dirlink"), outside);
        Files.createSymbolicLink(root.resolve("filelink.mcap"), outside.resolve("secret.mcap"));
        Files.createSymbolicLink(root.resolve("insidelink"), root.resolve("sub"));
        McapLocationResolver resolver = withRoot(root.toString());

        for (String path : new String[] {
                root + "/dirlink/secret.mcap",
                "file://" + root + "/dirlink/secret.mcap",
                root + "/filelink.mcap",
                "local:///dirlink/secret.mcap",
                "local:///filelink.mcap"}) {
            assertThatThrownBy(() -> resolver.resolve(path))
                    .as(path)
                    .isInstanceOf(McapException.class)
                    .hasMessageContaining("is a symbolic link to a location outside local.location");
        }
        // Links that stay inside are resolved, so Trino opens the checked target
        assertResolves(resolver, root + "/insidelink/x.mcap", "local:///sub/x.mcap");
        assertResolves(resolver, root + "/sub/missing.mcap", "local:///sub/missing.mcap");
    }

    @Test
    void testLocalLocationThatIsASymbolicLink(@TempDir Path tempDir)
            throws IOException
    {
        Path realRoot = Files.createDirectory(tempDir.resolve("real"));
        Path linkedRoot = Files.createSymbolicLink(tempDir.resolve("linked"), realRoot);
        Files.writeString(realRoot.resolve("x.mcap"), "x");
        McapLocationResolver resolver = withRoot(linkedRoot.toString());

        assertResolves(resolver, linkedRoot + "/x.mcap", "local:///x.mcap");
        assertResolves(resolver, realRoot.toRealPath() + "/x.mcap", "local:///x.mcap");
    }

    @Test
    void testLocalUriEscapeIsRejected()
    {
        assertThatThrownBy(() -> RESOLVER.resolve("local:///../etc/x.mcap"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("outside local.location");
    }

    @Test
    void testNulCharacterIsInvalidPath()
    {
        for (String path : new String[] {"/data/a\u0000b.mcap", "local:///sub/f\u0000.mcap", "file:///data/a\u0000b.mcap"}) {
            assertErrorCode(RESOLVER, path, McapErrorCode.MCAP_INVALID_PATH);
        }
    }

    @Test
    void testLocalUriEdgeCases()
    {
        assertResolves(RESOLVER, "LOCAL:///x.mcap", "local:///x.mcap");
        assertResolves(RESOLVER, "local:///a/../x.mcap", "local:///x.mcap");
        assertThatThrownBy(() -> RESOLVER.resolve("local:////etc/passwd"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("outside local.location");
        assertThatThrownBy(() -> RESOLVER.resolve("local://host/x.mcap"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("URIs with a host are not supported");
        assertThatThrownBy(() -> RESOLVER.resolve("local:///"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("is the local.location directory");
    }

    @Test
    void testFileSchemeIsCaseInsensitive()
    {
        assertResolves(RESOLVER, "FILE:///data/x.mcap", "local:///x.mcap");
        assertResolves(RESOLVER, "File:///data/x.mcap", "local:///x.mcap");
        assertThatThrownBy(() -> RESOLVER.resolve("FILE:///etc/x.mcap"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("outside local.location");
    }
}
