package net.flectone.pulse.persistence.database.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.UUID;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.persistence.database.DatabaseImpl;
import net.flectone.pulse.persistence.database.H2DatabaseTestFixture;
import net.flectone.pulse.util.random.RandomGeneratorImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("FPlayerDAO integration")
class FPlayerDAOIntegrationTest {

    @Test
    @DisplayName("should persist players, resolve by UUID/name/IP/online, and preserve IDs across rename and UUID switch")
    void shouldHandleInsertLookupRenameAndUuidSwitchOnRealH2(@TempDir Path tempDir) throws IOException {
        // given
        DatabaseImpl db = H2DatabaseTestFixture.open(tempDir, "fplayer-test");
        try {
            FPlayerDAO dao = new FPlayerDAO(db, new RandomGeneratorImpl(), mock(FLogger.class));
            UUID aliceUuid = UUID.randomUUID();
            UUID bobUuid = UUID.randomUUID();

            // when
            // insert Alice (online) and Bob (offline)
            FPlayer alice = dao.insertOrUpdate(aliceUuid, "Alice", "10.0.0.1", true);
            FPlayer bob = dao.insertOrUpdate(bobUuid, "Bob", "10.0.0.1", false);

            // then
            assertTrue(alice.id() > 0);
            assertTrue(bob.id() > alice.id());
            assertEquals(alice.id(), dao.getFPlayer(aliceUuid).id());
            assertEquals(alice.id(), dao.getFPlayer("Alice").id());
            assertEquals(alice.id(), dao.getFPlayer("alice").id());
            assertEquals(2, dao.getFPlayersByIp("10.0.0.1").size());
            assertEquals(1, dao.getOnlineFPlayers().size());
            assertEquals("Alice", dao.getOnlineFPlayers().getFirst().name());
            assertEquals(alice.id(), dao.getFPlayer(InetAddress.getByName("10.0.0.1")).id());

            // when
            // rename Alice keeping UUID and switch Bob UUID keeping username
            FPlayer renamed = dao.insertOrUpdate(aliceUuid, "AliceRenamed", "10.0.0.2", true);
            UUID newBobUuid = UUID.randomUUID();
            FPlayer switchedUuid = dao.insertOrUpdate(newBobUuid, "Bob", "10.0.0.3", true);
            FPlayer missing = dao.getFPlayer("NonExistentPlayer");

            // then
            // IDs preserved and unknown player receives negative temporary ID
            assertEquals(alice.id(), renamed.id());
            assertEquals("AliceRenamed", dao.getFPlayer(aliceUuid).name());
            assertEquals(bob.id(), switchedUuid.id());
            assertEquals(newBobUuid, dao.getFPlayer("Bob").uuid());
            assertTrue(missing.id() < 0);
        } finally {
            db.disconnect();
        }
    }

    @Test
    @DisplayName("should ignore blank player names without overwriting existing nicknames or inserting empty rows")
    void shouldIgnoreBlankNamesWithoutOverwritingExistingNicknames(@TempDir Path tempDir) throws IOException {
        // given
        DatabaseImpl db = H2DatabaseTestFixture.open(tempDir, "fplayer-blank-name-test");
        try {
            FPlayerDAO dao = new FPlayerDAO(db, new RandomGeneratorImpl(), mock(FLogger.class));
            UUID aliceUuid = UUID.randomUUID();
            UUID ghostUuid = UUID.randomUUID();
            FPlayer alice = dao.insertOrUpdate(aliceUuid, "Alice", "10.0.0.1", true);

            // when
            FPlayer blankExisting = dao.insertOrUpdate(aliceUuid, "", null, true);
            FPlayer spacesExisting = dao.insertOrUpdate(aliceUuid, "   ", null, true);
            FPlayer blankNew = dao.insertOrUpdate(ghostUuid, "", null, true);

            // then
            assertTrue(blankExisting.isUnknown());
            assertTrue(spacesExisting.isUnknown());
            assertTrue(blankNew.isUnknown());

            FPlayer reloadedAlice = dao.getFPlayer(aliceUuid);
            assertEquals(alice.id(), reloadedAlice.id());
            assertEquals("Alice", reloadedAlice.name());
            assertEquals("10.0.0.1", reloadedAlice.ip());
            assertTrue(dao.getFPlayer(ghostUuid).isUnknown());
            assertEquals(1, dao.getFPlayers().size());
        } finally {
            db.disconnect();
        }
    }
}
