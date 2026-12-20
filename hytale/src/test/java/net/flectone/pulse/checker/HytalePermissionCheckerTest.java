package net.flectone.pulse.checker;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.integration.IntegrationModule;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.registry.PermissionRegistry;
import net.flectone.pulse.util.LazyInstance;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("HytalePermissionChecker")
class HytalePermissionCheckerTest {

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("should fall back to default permission value when LuckPerms integration is enabled")
    void shouldReturnDefaultValueWhenLuckPermsIntegrationIsEnabled() {
        // given
        IntegrationModule integration = mock(IntegrationModule.class);
        given(integration.containsEnabledChild(ModuleName.INTEGRATION_LUCKPERMS)).willReturn(true);

        LazyInstance<IntegrationModule> lazyIntegration = mock(LazyInstance.class);
        given(lazyIntegration.get()).willReturn(integration);

        HytalePermissionChecker checker = new HytalePermissionChecker(
                mock(PlatformPlayerAdapter.class),
                mock(PermissionRegistry.class),
                lazyIntegration
        );
        FPlayer player = mock(FPlayer.class);

        // when
        boolean allowedDefault = checker.checkPlatform(player, "flectonepulse.chat", true);
        boolean deniedDefault = checker.checkPlatform(player, "flectonepulse.admin", false);

        // then
        assertTrue(allowedDefault);
        assertFalse(deniedDefault);
    }
}
