package net.flectone.pulse.persistence.database;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Path;
import net.flectone.pulse.config.Config;
import net.flectone.pulse.constant.DatabaseType;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.persistence.database.dao.VersionDAO;
import net.flectone.pulse.persistence.database.migration.H2StoreMigrator;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import net.flectone.pulse.resolver.SystemVariableResolverImpl;
import net.flectone.pulse.util.LazyInstance;
import net.flectone.pulse.util.backup.BackupCreator;
import net.flectone.pulse.util.loader.DriverLoader;
import net.flectone.pulse.util.version.VersionComparatorImpl;
import org.h2.Driver;

public final class H2DatabaseTestFixture {

    private H2DatabaseTestFixture() {
    }

    @SuppressWarnings("unchecked")
    public static DatabaseImpl open(Path tempDir, String dbName) throws IOException {
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        Config.Database.PoolSettings poolSettings = new Config.Database.PoolSettings(4, 1, 1800000L, 0L, 30000L);
        Config.Database dbConfig = new Config.Database(
                true,
                DatabaseType.H2,
                dbName,
                "localhost",
                "3306",
                "root",
                "",
                "",
                "",
                poolSettings
        );
        given(fileFacade.config().database()).willReturn(dbConfig);
        given(fileFacade.config().version()).willReturn("1.15.0");
        given(fileFacade.getPreInitVersion()).willReturn("1.15.0");

        PlatformServerAdapter serverAdapter = mock(PlatformServerAdapter.class);
        given(serverAdapter.getResource(anyString())).willAnswer(inv -> {
            String path = inv.getArgument(0);
            return DatabaseImpl.class.getClassLoader().getResourceAsStream(path);
        });

        DriverLoader driverLoader = mock(DriverLoader.class);
        given(driverLoader.getOrLoad(any())).willReturn(new Driver());

        LazyInstance<VersionDAO> lazyVersionDao = mock(LazyInstance.class);
        DatabaseImpl database = new DatabaseImpl(
                fileFacade,
                new VersionComparatorImpl(),
                tempDir,
                new SystemVariableResolverImpl(),
                serverAdapter,
                mock(FLogger.class),
                lazyVersionDao,
                mock(BackupCreator.class),
                driverLoader,
                mock(H2StoreMigrator.class)
        );

        VersionDAO realVersionDao = new VersionDAO(database);
        given(lazyVersionDao.get()).willReturn(realVersionDao);

        database.connect();
        assertFalse(database.isClosed());
        return database;
    }
}
