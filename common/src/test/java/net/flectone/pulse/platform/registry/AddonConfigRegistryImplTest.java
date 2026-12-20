package net.flectone.pulse.platform.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import net.flectone.pulse.config.AddonConfig;
import net.flectone.pulse.config.AddonLocalization;
import net.flectone.pulse.config.Command;
import net.flectone.pulse.config.Config;
import net.flectone.pulse.config.Integration;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.constant.AddonFileTarget;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.file.FilePathProvider;
import net.flectone.pulse.file.FileWriter;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.file.FilePack;
import net.flectone.pulse.model.value.Destination;
import net.flectone.pulse.model.value.Times;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.LazyInstance;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.dataformat.yaml.YAMLMapper;

@DisplayName("AddonConfigRegistryImpl")
class AddonConfigRegistryImplTest {

    private static final ObjectMapper YAML_MAPPER = YAMLMapper.builder()
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
            .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_PROPERTIES)
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .build();

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("should merge configs preserving user maps, switch Destination cleanly, repair corrupt YAML, and resolve locales")
    void shouldMergeConfigsRepairCorruptYamlAndResolveLocales(@TempDir Path tempDir) {
        // given
        FileWriter fileWriter = mock(FileWriter.class);
        FilePathProvider pathProvider = mock(FilePathProvider.class);
        SocialService socialService = mock(SocialService.class);

        Map<String, Object> initialMessageAddons = new LinkedHashMap<>();
        initialMessageAddons.put("my_addon", Map.of(
                "enable", false,
                "labels", Map.of("only_kept", "value"),
                "destination", Map.of("type", "TITLE", "subtext", "Hello", "times", Map.of("fade_in", 5, "stay", 30, "fade_out", 10))
        ));
        initialMessageAddons.put("corrupt_addon", "not_a_yaml_mapping_for_record");

        Localization enLoc = mock(Localization.class);
        given(enLoc.addons()).willReturn(Map.of("my_loc", Map.of("greeting", "Custom EN")));
        given(enLoc.withAddons(any())).willAnswer(inv -> {
            Localization copy = mock(Localization.class);
            given(copy.addons()).willReturn(inv.getArgument(0));
            return copy;
        });

        Localization ruByLoc = mock(Localization.class);
        given(ruByLoc.addons()).willReturn(Map.of());
        given(ruByLoc.withAddons(any())).willAnswer(inv -> {
            Localization copy = mock(Localization.class);
            given(copy.addons()).willReturn(inv.getArgument(0));
            return copy;
        });

        Message message = mock(Message.class);
        given(message.addons()).willReturn(initialMessageAddons);
        given(message.withAddons(any())).willAnswer(inv -> {
            Message copy = mock(Message.class);
            given(copy.addons()).willReturn(inv.getArgument(0));
            return copy;
        });

        Config config = mock(Config.class, RETURNS_DEEP_STUBS);
        given(config.language().type()).willReturn("en_us");
        given(config.language().byPlayer()).willReturn(true);

        AtomicReference<FilePack> packRef = new AtomicReference<>(new FilePack(
                mock(Command.class), config, mock(Integration.class), message, mock(Permission.class),
                Map.of("en_us", enLoc, "ru_by", ruByLoc)
        ));

        FileFacade fileFacade = mock(FileFacade.class);
        given(fileFacade.message()).willAnswer(_ -> packRef.get().message());
        given(fileFacade.config()).willAnswer(_ -> packRef.get().config());
        given(fileFacade.localizations()).willAnswer(_ -> packRef.get().localizations());
        willAnswer(inv -> {
            UnaryOperator<FilePack> updater = inv.getArgument(0);
            packRef.set(updater.apply(packRef.get()));
            return null;
        }).given(fileFacade).updateFilePack(any());
        given(pathProvider.get(any())).willReturn(tempDir.resolve("message.yml"));

        LazyInstance<FileFacade> lazyFacade = mock(LazyInstance.class);
        given(lazyFacade.get()).willReturn(fileFacade);
        LazyInstance<FileWriter> lazyWriter = mock(LazyInstance.class);
        given(lazyWriter.get()).willReturn(fileWriter);
        LazyInstance<SocialService> lazySocial = mock(LazyInstance.class);
        given(lazySocial.get()).willReturn(socialService);

        AddonConfigRegistryImpl configRegistry = new AddonConfigRegistryImpl(
                YAML_MAPPER, mock(FLogger.class), pathProvider, lazyFacade, lazyWriter, lazySocial
        );

        // when & then
        // invalid keys and type conflicts rejected
        assertThrows(IllegalArgumentException.class, () ->
                configRegistry.register(AddonFileTarget.MESSAGE, "Bad Key!", SampleAddonConfig.class, defaultSample(), null));

        AddonConfig<SampleAddonConfig> registered = configRegistry.register(
                AddonFileTarget.MESSAGE, "my_addon", SampleAddonConfig.class, defaultSample(), "Sample description"
        );
        assertThrows(IllegalArgumentException.class, () ->
                configRegistry.register(AddonFileTarget.MESSAGE, "my_addon", SampleLoc.class, new SampleLoc("x"), null));

        // then
        // merged config preserves user map and switched Destination
        SampleAddonConfig loaded = registered.get();
        assertFalse(loaded.enable());
        assertEquals("default-prefix", loaded.prefix());
        assertEquals(Map.of("only_kept", "value"), loaded.labels());
        assertEquals(Destination.Type.TITLE, loaded.destination().type());
        assertEquals(new Times(5, 30, 10), loaded.destination().times());
        assertEquals("Hello", loaded.destination().subtext());

        // when & then
        // corrupted YAML repairs cleanly to default
        AddonConfig<SampleAddonConfig> corrupt = configRegistry.register(
                AddonFileTarget.MESSAGE, "corrupt_addon", SampleAddonConfig.class, defaultSample(), null
        );
        assertEquals(defaultSample(), corrupt.get());

        // when
        // localization registered and initialized
        AddonLocalization<SampleLoc> loc = configRegistry.registerLocalization(
                "my_loc",
                SampleLoc.class,
                Map.of("en_us", new SampleLoc("Default EN"), "ru_ru", new SampleLoc("Привет")),
                "Loc desc"
        );
        configRegistry.initialize();

        FPlayer russianPlayer = mock(FPlayer.class);
        given(socialService.getSetting(russianPlayer, SettingText.LOCALE)).willReturn("ru_by");

        // then
        // locale lookup + ru_by to ru_ru regional fallback + unknown to en_us fallback
        assertEquals("Custom EN", loc.get("en_us").greeting());
        assertEquals("Привет", loc.get("ru_by").greeting());
        assertEquals("Custom EN", loc.get("de_de").greeting());
        assertEquals("Привет", loc.get(russianPlayer).greeting());

        // when
        // save persists updated value
        SampleAddonConfig updated = new SampleAddonConfig(true, "saved-prefix", Map.of("k", "v"), Destination.EMPTY_CHAT);
        registered.save(updated);

        // then
        assertEquals("saved-prefix", registered.get().prefix());
        then(fileWriter).should(atLeastOnce()).save(any(), any(), eq(false));
    }

    private static SampleAddonConfig defaultSample() {
        return new SampleAddonConfig(
                true,
                "default-prefix",
                Map.of("default_key", "default_val", "only_kept", "old"),
                Destination.EMPTY_CHAT
        );
    }

    public record SampleAddonConfig(
            boolean enable,
            String prefix,
            Map<String, String> labels,
            Destination destination
    ) {
    }

    public record SampleLoc(String greeting) {
    }
}
