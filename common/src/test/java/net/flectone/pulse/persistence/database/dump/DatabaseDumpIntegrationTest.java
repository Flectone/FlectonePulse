package net.flectone.pulse.persistence.database.dump;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.flectone.pulse.exception.DatabaseDumpException;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.Moderation;
import net.flectone.pulse.model.value.PlayTime;
import net.flectone.pulse.persistence.database.DatabaseImpl;
import net.flectone.pulse.persistence.database.H2DatabaseTestFixture;
import net.flectone.pulse.persistence.database.dao.FPlayerDAO;
import net.flectone.pulse.persistence.database.dao.ModerationDAO;
import net.flectone.pulse.persistence.database.dao.TimeDAO;
import net.flectone.pulse.util.backup.BackupCreator;
import net.flectone.pulse.util.random.RandomGeneratorImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;

@DisplayName("DatabaseExporter and DatabaseImporter integration")
class DatabaseDumpIntegrationTest {

    @Test
    @DisplayName("should round-trip all tables and restart identity sequences above max imported ID")
    void shouldRoundTripDumpAndRestartIdentities(@TempDir Path tempDir) throws IOException {
        // given
        Path dumpFile = tempDir.resolve("flectonepulse-dump.json");
        ObjectMapper jsonMapper = new ObjectMapper();
        DumpValueConverter converter = new DumpValueConverter();
        FLogger logger = mock(FLogger.class);
        UUID aliceUuid = UUID.randomUUID();
        long now = System.currentTimeMillis();
        int exportedAliceId;

        // when
        // populate source H2 DB and export dump
        DatabaseImpl sourceDb = H2DatabaseTestFixture.open(tempDir, "dump-source");
        try {
            FPlayerDAO playerDao = new FPlayerDAO(sourceDb, new RandomGeneratorImpl(), logger);
            ModerationDAO modDao = new ModerationDAO(sourceDb);
            TimeDAO timeDao = new TimeDAO(sourceDb);

            FPlayer alice = playerDao.insertOrUpdate(aliceUuid, "DumpAlice", "192.168.1.10", true);
            exportedAliceId = alice.id();
            modDao.insert(alice, now, now + 300_000L, "Dump mute reason", alice.id(), Moderation.Type.MUTE, "lobby");
            timeDao.saveSession(new PlayTime(-1, alice.id(), 1_700_000_000_000L, now, 99_000L, 4));

            DatabaseExporter exporter = new DatabaseExporter(sourceDb, converter, jsonMapper, logger);
            long exportedRows = exporter.export(dumpFile);
            assertTrue(exportedRows >= 4, "Expected version + player + moderation + playtime rows exported");
            assertTrue(Files.size(dumpFile) > 0);
        } finally {
            sourceDb.disconnect();
        }

        // when
        // import dump into fresh target H2 DB
        DatabaseImpl targetDb = H2DatabaseTestFixture.open(tempDir, "dump-target");
        try {
            DatabaseImporter importer = new DatabaseImporter(targetDb, converter, mock(BackupCreator.class), jsonMapper, logger);
            long importedRows = importer.load(dumpFile, "1.15.0");

            FPlayerDAO targetPlayerDao = new FPlayerDAO(targetDb, new RandomGeneratorImpl(), logger);
            ModerationDAO targetModDao = new ModerationDAO(targetDb);
            TimeDAO targetTimeDao = new TimeDAO(targetDb);

            FPlayer restoredAlice = targetPlayerDao.getFPlayer(aliceUuid);
            List<Moderation> restoredMutes = targetModDao.getValid(restoredAlice, Moderation.Type.MUTE, "lobby", 10, 0);
            PlayTime restoredTime = targetTimeDao.getByPlayer(restoredAlice).orElseThrow();
            FPlayer freshBob = targetPlayerDao.insertOrUpdate(UUID.randomUUID(), "PostImportBob", "192.168.1.11", true);

            // then
            // exact data restored and identity sequence restarted above max imported ID
            assertTrue(importedRows >= 4);
            assertEquals(exportedAliceId, restoredAlice.id());
            assertEquals("DumpAlice", restoredAlice.name());
            assertEquals("192.168.1.10", restoredAlice.ip());
            assertEquals(1, restoredMutes.size());
            assertEquals("Dump mute reason", restoredMutes.getFirst().reason());
            assertEquals(1_700_000_000_000L, restoredTime.first());
            assertEquals(99_000L, restoredTime.total());
            assertEquals(4, restoredTime.sessions());
            assertTrue(freshBob.id() > exportedAliceId);
        } finally {
            targetDb.disconnect();
        }
    }

    @Test
    @DisplayName("should reject dumps with unsupported future format version or missing format field")
    void shouldRejectCorruptAndFutureFormatDumps(@TempDir Path tempDir) throws IOException {
        // given
        DatabaseImpl targetDb = H2DatabaseTestFixture.open(tempDir, "dump-corrupt");
        try {
            DatabaseImporter importer = new DatabaseImporter(
                    targetDb, new DumpValueConverter(), mock(BackupCreator.class), new ObjectMapper(), mock(FLogger.class)
            );
            Path futureDump = tempDir.resolve("future.json");
            Files.writeString(futureDump, "{\"format\": 999, \"tables\": {}}");
            Path missingFormatDump = tempDir.resolve("no-format.json");
            Files.writeString(missingFormatDump, "{\"tables\": {}}");

            // when & then
            assertThrows(DatabaseDumpException.class, () -> importer.load(futureDump, "1.15.0"));
            assertThrows(DatabaseDumpException.class, () -> importer.load(missingFormatDump, "1.15.0"));
        } finally {
            targetDb.disconnect();
        }
    }
}
