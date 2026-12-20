package net.flectone.pulse.checker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.mock;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.Cooldown;
import net.flectone.pulse.persistence.repository.CooldownRepository;
import net.flectone.pulse.persistence.repository.CooldownRepositoryImpl;
import net.flectone.pulse.platform.registry.ProxyRegistry;
import net.flectone.pulse.platform.sender.ProxySender;
import net.flectone.pulse.scheduler.SchedulerRunnable;
import net.flectone.pulse.scheduler.TaskScheduler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("CooldownCheckerImpl and CooldownRepositoryImpl")
class CooldownCheckerImplTest {

    @Test
    @DisplayName("should arm cooldown, block retries, isolate owners/players, re-arm after expiry, and sync proxy once")
    void shouldEnforceCooldownLifecycleIsolationAndProxySync() {
        // given
        Cache<CooldownRepository.CooldownKey, AtomicLong> cache = Caffeine.newBuilder().build();
        ProxyRegistry proxyRegistry = mock(ProxyRegistry.class);
        ProxySender proxySender = mock(ProxySender.class);
        TaskScheduler scheduler = mock(TaskScheduler.class);

        given(proxyRegistry.hasEnabledProxy()).willReturn(true);
        willAnswer(inv -> {
            inv.getArgument(0, SchedulerRunnable.class).run();
            return null;
        }).given(scheduler).runAsync(any(SchedulerRunnable.class));

        CooldownRepositoryImpl repository = new CooldownRepositoryImpl(cache, proxyRegistry, proxySender, scheduler);
        CooldownCheckerImpl checker = new CooldownCheckerImpl(repository);
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        Cooldown fiveSeconds = new Cooldown(true, 100L);

        // when & then
        // null/disabled cooldown never blocks
        assertFalse(checker.check(alice, null, "chat"));
        assertFalse(checker.check(alice, Cooldown.DEFAULT, "chat"));
        assertEquals(0L, repository.getTimeLeft(alice, Cooldown.DEFAULT, "chat"));

        // when
        // first call arms cooldown and immediate retry is blocked
        boolean firstAttempt = checker.check(alice, fiveSeconds, "chat");
        boolean secondAttempt = checker.check(alice, fiveSeconds, "chat");

        // then
        // armed once, proxy synced once, other owners/players unaffected
        assertFalse(firstAttempt);
        assertTrue(secondAttempt);
        assertTrue(repository.getTimeLeft(alice, fiveSeconds, "chat") > 0);
        then(proxySender).should().send(eq(FPlayer.UNKNOWN), eq(ModuleName.UPDATE_CACHE_COOLDOWN), any(), any());
        assertFalse(checker.check(alice, fiveSeconds, "tell"));
        assertFalse(checker.check(bob, fiveSeconds, "chat"));

        // given
        // expired timestamp in cache
        long past = System.currentTimeMillis() - 5_000L;
        cache.put(new CooldownRepository.CooldownKey(alice, "expired_cmd"), new AtomicLong(past));

        // when & then
        // reports 0 time left, re-arms cleanly, and blocks subsequent call
        assertEquals(0L, repository.getTimeLeft(alice, fiveSeconds, "expired_cmd"));
        assertFalse(checker.check(alice, fiveSeconds, "expired_cmd"));
        assertTrue(checker.check(alice, fiveSeconds, "expired_cmd"));
    }
}
