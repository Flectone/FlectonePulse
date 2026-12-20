package net.flectone.pulse.persistence.database.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.Moderation;
import net.flectone.pulse.persistence.database.DatabaseImpl;
import net.flectone.pulse.persistence.database.H2DatabaseTestFixture;
import net.flectone.pulse.util.random.RandomGeneratorImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("ModerationDAO integration")
class ModerationDAOIntegrationTest {

    @Test
    @DisplayName("should filter expired, server-scoped, and revoked punishments while preserving audit history")
    void shouldFilterExpiredServerScopedAndRevokedPunishmentsOnRealH2(@TempDir Path tempDir) throws IOException {
        // given
        DatabaseImpl db = H2DatabaseTestFixture.open(tempDir, "moderation-test");
        try {
            FPlayerDAO playerDao = new FPlayerDAO(db, new RandomGeneratorImpl(), mock(FLogger.class));
            ModerationDAO modDao = new ModerationDAO(db);
            FPlayer target = playerDao.insertOrUpdate(UUID.randomUUID(), "Griefer", "127.0.0.1", true);
            FPlayer mod = playerDao.insertOrUpdate(UUID.randomUUID(), "Admin", "127.0.0.2", true);
            long now = System.currentTimeMillis();

            // when
            // insert active, expired, and permanent punishments across servers
            Moderation activeLobbyMute = modDao.insert(target, now, now + 60_000L, "spam", mod.id(), Moderation.Type.MUTE, "lobby");
            Moderation expiredLobbyMute = modDao.insert(target, now - 20_000L, now - 1_000L, "old", mod.id(), Moderation.Type.MUTE, "lobby");
            Moderation permSurvivalMute = modDao.insert(target, now, Moderation.PERMANENT_TIME, "perm", mod.id(), Moderation.Type.MUTE, "survival");

            // then
            // global and server-scoped queries filter expired and return distinct player names
            assertNotNull(activeLobbyMute);
            assertNotNull(expiredLobbyMute);
            assertNotNull(permSurvivalMute);
            assertEquals(2, modDao.getValid(target, Moderation.Type.MUTE, null, 10, 0).size());
            assertEquals(3, modDao.getTotalCount(target, Moderation.Type.MUTE, null));
            assertEquals(2, modDao.getTotalValidCount(target, Moderation.Type.MUTE, null));
            assertEquals(List.of("Griefer"), modDao.getValidPlayersNames(Moderation.Type.MUTE, null));
            assertEquals(1, modDao.getValid(target, Moderation.Type.MUTE, "lobby", 10, 0).size());
            assertEquals(1, modDao.getValid(target, Moderation.Type.MUTE, "survival", 10, 0).size());

            // when
            // revoke active lobby mute
            modDao.updateValid(activeLobbyMute.id(), "lobby");

            // then
            // removed from valid queries and retained in full history
            assertEquals(Optional.empty(), modDao.getValidById("lobby", activeLobbyMute.id()));
            assertEquals(0, modDao.getValid(target, Moderation.Type.MUTE, "lobby", 10, 0).size());
            assertEquals(2, modDao.getAll(target, Moderation.Type.MUTE, "lobby", 10, 0).size());
        } finally {
            db.disconnect();
        }
    }
}
