package io.trino.plugin.mcap;

import static com.google.inject.multibindings.OptionalBinder.newOptionalBinder;

import com.google.inject.Binder;
import com.google.inject.Module;
import com.google.inject.Scopes;
import io.trino.filesystem.local.LocalFileSystemConfig;

/**
 * Binds the MCAP connector. File access, including S3, comes from Trino's
 * FileSystemModule, which McapConnectorFactory installs alongside this module.
 */
public class McapModule implements Module {

    @Override
    public void configure(Binder binder) {
        binder.bind(McapConnector.class).in(Scopes.SINGLETON);

        // FileSystemModule only binds this when fs.native-local.enabled=true
        newOptionalBinder(binder, LocalFileSystemConfig.class);
        binder.bind(McapLocationResolver.class).in(Scopes.SINGLETON);
    }
}
