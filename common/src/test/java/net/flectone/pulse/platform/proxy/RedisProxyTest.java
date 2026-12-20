package net.flectone.pulse.platform.proxy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import net.flectone.pulse.constant.DatabaseType;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.listener.proxy.RedisProxyListener;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.resolver.SystemVariableResolver;
import net.flectone.pulse.util.LazyInstance;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RedisProxy")
class RedisProxyTest {

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("should skip opening Redis connection when database type is local SQLITE")
    void shouldSkipRedisConnectionUnderLocalSqliteDatabase() {
        // given
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        FLogger fLogger = mock(FLogger.class);
        LazyInstance<RedisProxyListener> listener = mock(LazyInstance.class);
        SystemVariableResolver envResolver = mock(SystemVariableResolver.class);

        given(fileFacade.config().database().type()).willReturn(DatabaseType.SQLITE);
        given(fileFacade.config().proxy().redis().enable()).willReturn(true);

        RedisProxy redisProxy = new RedisProxy(fileFacade, fLogger, listener, envResolver);

        // when
        redisProxy.onEnable();

        // then
        assertFalse(redisProxy.isEnable());
        then(fLogger).should(never()).warning(any(String.class), any(Throwable.class));
        then(listener).should(never()).get();
    }
}
