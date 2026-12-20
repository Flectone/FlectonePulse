package net.flectone.pulse.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.PlayTime;
import net.flectone.pulse.persistence.database.DatabaseImpl;
import net.flectone.pulse.persistence.database.H2DatabaseTestFixture;
import net.flectone.pulse.persistence.database.dao.FPlayerDAO;
import net.flectone.pulse.persistence.database.dao.TimeDAO;
import net.flectone.pulse.persistence.repository.PlaytimeRepositoryImpl;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.util.random.RandomGeneratorImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("PlaytimeServiceImpl integration")
class PlaytimeServiceImplIntegrationTest {

    @Test
    @DisplayName("should migrate legacy players, import first-join history, increment sessions, and pause during AFK")
    void shouldManagePlaytimeMigrationImportSessionsAndAfkPauseOnRealH2(@TempDir Path tempDir) throws IOException {
        // given
        DatabaseImpl db = H2DatabaseTestFixture.open(tempDir, "playtime-test");
        try {
            FPlayerDAO playerDao = new FPlayerDAO(db, new RandomGeneratorImpl(), mock(FLogger.class));
            PlaytimeRepositoryImpl repo = new PlaytimeRepositoryImpl(Caffeine.newBuilder().build(), new TimeDAO(db));
            FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
            FPlayerService fPlayerService = mock(FPlayerService.class);
            PlatformPlayerAdapter platformAdapter = mock(PlatformPlayerAdapter.class);
            given(fileFacade.config().database().usePlaytimeTracking()).willReturn(true);

            PlaytimeServiceImpl service = new PlaytimeServiceImpl(fileFacade, repo, fPlayerService, platformAdapter);
            FPlayer veteran = playerDao.insertOrUpdate(UUID.randomUUID(), "Veteran", "127.0.0.1", true);
            FPlayer newcomer = playerDao.insertOrUpdate(UUID.randomUUID(), "Newcomer", "127.0.0.2", true);

            given(fPlayerService.findAllFPlayers()).willReturn(List.of(veteran, FPlayer.UNKNOWN));
            given(platformAdapter.getPlayedTime(veteran)).willReturn(new PlayTime(-1, veteran.id(), 1_000_000L, 2_000_000L, 500_000L, 3));

            // when
            // initialize migrates existing players
            service.initialize();

            // then
            assertEquals(1, service.getPlayTimesCount());
            PlayTime migrated = service.getPlayTime(veteran);
            assertNotNull(migrated);
            assertEquals(500_000L, migrated.total());
            assertEquals(1_000_000L, migrated.first());

            // when
            // newcomer joins first time, then rejoins
            given(platformAdapter.getPlayedTime(newcomer)).willReturn(new PlayTime(-1, newcomer.id(), 5_000_000L, 0L, 120_000L, 1));
            service.updateJoinSession(newcomer, true);
            PlayTime imported = service.getPlayTime(newcomer);

            service.updateJoinSession(newcomer, false);
            PlayTime secondSession = service.getPlayTime(newcomer);

            // then
            assertNotNull(imported);
            assertEquals(5_000_000L, imported.first());
            assertEquals(120_000L, imported.total());
            assertEquals(1, imported.sessions());
            assertNotNull(secondSession);
            assertEquals(2, secondSession.sessions());
            assertTrue(secondSession.total() >= 120_000L);

            // when
            // enter AFK, save last session while AFK, then leave AFK
            service.saveAfkSession(newcomer, true);
            PlayTime whileAfk = service.getPlayTime(newcomer);
            service.updateLastSession(newcomer);
            PlayTime afterQuitWhileAfk = service.getPlayTime(newcomer);
            service.saveAfkSession(newcomer, false);
            PlayTime afterLeavingAfk = service.getPlayTime(newcomer);

            // then
            assertNotNull(whileAfk);
            assertTrue(whileAfk.last() < 0);
            assertEquals(whileAfk.total(), afterQuitWhileAfk.total());
            assertTrue(afterLeavingAfk.last() > 0);
        } finally {
            db.disconnect();
        }
    }
}
