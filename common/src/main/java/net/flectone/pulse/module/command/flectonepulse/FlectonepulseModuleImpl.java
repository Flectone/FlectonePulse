package net.flectone.pulse.module.command.flectonepulse;

import com.alessiodp.libby.Library;
import com.alessiodp.libby.relocation.Relocation;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.BuildConfig;
import net.flectone.pulse.FlectonePulse;
import net.flectone.pulse.config.Command;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.dispatcher.MessageDispatcher;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.dto.MetricsDTO;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.EventMetadata;
import net.flectone.pulse.model.event.message.context.ComponentMessageContext;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.module.command.flectonepulse.web.SparkServer;
import net.flectone.pulse.module.command.flectonepulse.web.service.UrlService;
import net.flectone.pulse.persistence.database.dump.DatabaseExporter;
import net.flectone.pulse.persistence.database.dump.DatabaseImporter;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.controller.ModuleCommandController;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.formatter.TimeFormatter;
import net.flectone.pulse.platform.provider.CommandParserProvider;
import net.flectone.pulse.resolver.LibraryResolver;
import net.flectone.pulse.resolver.ReflectionResolver;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.MetricsService;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.LazyInstance;
import net.flectone.pulse.util.WebUtil;
import net.kyori.adventure.text.Component;
import org.apache.commons.lang3.Strings;
import org.incendo.cloud.context.CommandContext;
import org.incendo.cloud.suggestion.BlockingSuggestionProvider;
import org.incendo.cloud.suggestion.Suggestion;
import org.jspecify.annotations.NonNull;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class FlectonepulseModuleImpl implements FlectonepulseModule {

    private static final String SPARK_CLASS = BuildConfig.RELOCATED_PATTERN + ".spark.Service";
    private static final String PASTES_DEV_URL = "https://pastes.dev/";
    private static final URI API_PASTES_DEV = URI.create("https://api.pastes.dev/post");
    private static final String ZIP_EXTENSION = ".zip";
    private static final String JSON_EXTENSION = ".json";

    private final Cache<String, List<Suggestion>> suggestionCache = Caffeine.newBuilder()
            .expireAfterWrite(5, TimeUnit.SECONDS)
            .maximumSize(10)
            .build();

    private final LazyInstance<SparkServer> sparkServer;
    private final LazyInstance<UrlService> urlService;
    private final FileFacade fileFacade;
    private final FlectonePulse flectonePulse;
    private final CommandParserProvider commandParserProvider;
    private final TimeFormatter timeFormatter;
    private final ReflectionResolver reflectionResolver;
    private final TaskScheduler taskScheduler;
    private final MessageDispatcher messageDispatcher;
    private final ModuleController moduleController;
    private final ModuleCommandController commandModuleController;
    private final DateTimeFormatter dateTimeFormatter;
    private final MetricsService metricsService;
    private final MessagePipeline messagePipeline;
    private final SocialService socialService;
    private final DatabaseExporter databaseExporter;
    private final DatabaseImporter databaseImporter;
    private final Gson gson;
    private final Gson prettyGson = new GsonBuilder().setPrettyPrinting().create();
    private final HttpClient httpClient;
    private final @Named("projectPath") Path projectPath;
    private final FLogger fLogger;

    @Override
    public void onEnable() {
        String promptType = commandModuleController.addPrompt(this, 0, Localization.Command.Prompt::type);
        String file = commandModuleController.addPrompt(this, 1, Localization.Command.Prompt::value);
        commandModuleController.registerCommand(this, commandBuilder -> commandBuilder
                .permission(permission().name())
                .required(promptType, commandParserProvider.singleMessageParser(), typeSuggestion())
                .optional(file, commandParserProvider.singleMessageParser(), fileSuggestion())
        );

        if (reflectionResolver.hasClass(SPARK_CLASS)) {
            enableSpark();
        }
    }

    @Override
    public void onDisable() {
        if (reflectionResolver.hasClass(SPARK_CLASS)) {
            sparkServer.get().onDisable();
        }

        commandModuleController.clearPrompts(this);
    }

    @Override
    public void execute(FPlayer fPlayer, CommandContext<FPlayer> commandContext) {
        if (moduleController.isDisabledFor(this, fPlayer, true)) return;

        Operation operation = getOperation(commandContext);
        boolean needReload = switch (operation) {
            case DUMP -> {
                taskScheduler.runAsync(name(), () -> commandDump(fPlayer, operation));
                yield false;
            }
            case EDITOR -> {
                commandEditor(fPlayer, operation);
                yield false;
            }
            case EXPORT, EXPORT_ALL -> {
                commandExport(fPlayer, operation, commandContext);
                yield false;
            }
            case IMPORT -> commandImport(fPlayer, operation, commandContext);
            case DATABASE_EXPORT -> {
                commandDatabaseExport(fPlayer, operation, commandContext);
                yield false;
            }
            case DATABASE_IMPORT -> commandDatabaseImport(fPlayer, operation, commandContext);
            case RELOAD -> {
                sendMessageStarting(fPlayer, operation);
                yield true;
            }
        };

        if (!needReload) return;
        if (config().executeInMainThread()) {
            taskScheduler.runSync(() -> reload(fPlayer));
        } else {
            reload(fPlayer);
        }
    }

    @Override
    public void reload(FPlayer fPlayer) {
        try {
            Instant start = Instant.now();

            flectonePulse.reload();

            Instant end = Instant.now();

            String formattedTime = timeFormatter.format(fPlayer, Duration.between(start, end).toMillis());

            messageDispatcher.dispatch(EventMetadata.builder()
                    .destination(config().destination())
                    .sound(soundOrThrow())
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(this.name())
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(Strings.CS.replace(localization(fResolver).formatTrue(), "<time>", formattedTime))
                            .build()
                    )
                    .build()
            );

        } catch (Exception e) {
            fLogger.warning(e);

            String errorMessage = e.getLocalizedMessage() != null ? e.getLocalizedMessage() : e.getClass().getSimpleName();
            messageDispatcher.dispatch(EventMetadata.builder()
                    .destination(config().destination())
                    .messageContext(fResolver -> ComponentMessageContext.builder()
                            .base(MessageContext.builder()
                                    .module(this.name())
                                    .sender(fPlayer)
                                    .receiver(fResolver)
                                    .message(localization(fResolver).formatFalse())
                                    .tagResolver(messagePipeline.resolver("error", Component.text(errorMessage)))
                                    .build()
                            )
                            .component(Component.text(errorMessage))
                            .build()
                    )
                    .build()
            );

        }
    }

    @Override
    public ModuleName name() {
        return ModuleName.COMMAND_FLECTONEPULSE;
    }

    @Override
    public Command.Flectonepulse config() {
        return fileFacade.command().flectonepulse();
    }

    @Override
    public Permission.Command.Flectonepulse permission() {
        return fileFacade.permission().command().flectonepulse();
    }

    @Override
    public Localization.Command.Flectonepulse localization(FPlayer fPlayer) {
        return fileFacade.localization(socialService.getSetting(fPlayer, SettingText.LOCALE)).command().flectonepulse();
    }

    private boolean commandDump(FPlayer fPlayer, Operation operation) {
        sendMessageStarting(fPlayer, operation);

        MetricsDTO metricsDTO = metricsService.createMetrics();
        String prettyJson = prettyGson.toJson(metricsDTO);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(API_PASTES_DEV)
                .header("Content-Type", "text/json")
                .header("User-Agent", WebUtil.USER_AGENT)
                .timeout(WebUtil.REQUEST_TIMEOUT)
                .POST(HttpRequest.BodyPublishers.ofString(prettyJson))
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException | InterruptedException e) {
            fLogger.warning(e);
            return false;
        }

        if (response.statusCode() == 201) {
            JsonObject jsonResponse = gson.fromJson(response.body(), JsonObject.class);
            String pasteKey = jsonResponse.get("key").getAsString();
            String pasteUrl = PASTES_DEV_URL + pasteKey;

            messageDispatcher.dispatch(EventMetadata.builder()
                    .destination(config().destination())
                    .sound(soundOrThrow())
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(this.name())
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(Strings.CS.replace(localization(fResolver).formatDump(), "<url>", pasteUrl))
                            .build()
                    )
                    .build()
            );
        } else {
            messageDispatcher.dispatch(EventMetadata.builder()
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(ModuleName.ERROR)
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(Strings.CS.replace(localization(fResolver).dumpError(), "<error>", response.body()))
                            .build()
                    )
                    .build()
            );

            return false;
        }

        return true;
    }

    private boolean commandEditor(FPlayer fPlayer, Operation operation) {
        if (config().editor().host().isEmpty()) {
            messageDispatcher.dispatch(EventMetadata.builder()
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(ModuleName.ERROR)
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(localization(fResolver).nullHostEditor())
                            .build()
                    )
                    .build()
            );

            return false;
        }

        sendMessageStarting(fPlayer, operation);

        String url = urlService.get().generateUrl();

        reflectionResolver.hasClassOrElse(SPARK_CLASS, this::loadSparkLibrary);

        int port = config().editor().port();
        if (!isPortAvailable(port)) {
            sendNullPortMessage(fPlayer, port);
            return false;
        }

        enableSpark();

        if (!sparkServer.get().isEnable()) {
            sendNullPortMessage(fPlayer, port);
            return false;
        }

        messageDispatcher.dispatch(EventMetadata.builder()
                .destination(config().destination())
                .sound(soundOrThrow())
                .messageContext(fResolver -> MessageContext.builder()
                        .module(this.name())
                        .sender(fPlayer)
                        .receiver(fResolver)
                        .message(Strings.CS.replace(localization(fResolver).formatEditor(), "<url>", url))
                        .build()
                )
                .build()
        );

        return true;
    }

    private void sendNullPortMessage(FPlayer fPlayer, int port) {
        messageDispatcher.dispatch(EventMetadata.builder()
                .messageContext(fResolver -> MessageContext.builder()
                        .module(ModuleName.ERROR)
                        .sender(fPlayer)
                        .receiver(fResolver)
                        .message(Strings.CS.replace(localization(fResolver).nullPortEditor(), "<port>", String.valueOf(port)))
                        .build()
                )
                .build()
        );
    }

    private boolean isPortAvailable(int port) {
        if (sparkServer.get().isEnable()) return true;

        try (var _ = new ServerSocket(port)) {
            return true;
        } catch (IOException _) {
            return false;
        }
    }

    private boolean commandExport(FPlayer fPlayer, Operation operation, CommandContext<FPlayer> commandContext) {
        Path zipFile = resolveSafeProjectFile(getFilenameExported(commandContext));
        if (zipFile == null) return false;

        sendMessageStarting(fPlayer, operation);

        if (zipFile.toFile().exists()) {
            messageDispatcher.dispatch(EventMetadata.builder()
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(ModuleName.ERROR)
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(Strings.CS.replace(localization(fResolver).fileExist(), "<file>", zipFile.getFileName().toString()))
                            .build()
                    )
                    .build()
            );

            return false;
        }

        try (FileSystem zipFileSystem = FileSystems.newFileSystem(zipFile, Map.of("create", "true"));
             Stream<Path> filesStream = Files.walk(projectPath)) {

            filesStream
                    .filter(path -> !path.equals(zipFile))
                    .filter(path -> {
                        String fileName = path.getFileName().toString();
                        if (fileName.endsWith(".zip")
                                || fileName.endsWith(".rar")
                                || fileName.endsWith(".7z")
                                || fileName.endsWith(".tar")) {
                            return false;
                        }

                        if (operation == Operation.EXPORT_ALL) return true;

                        String pathString = path.toString();
                        return !pathString.contains(projectPath.getFileName() + File.separator + "libraries")
                                && !pathString.contains(projectPath.getFileName() + File.separator + "backups")
                                && !pathString.contains(projectPath.getFileName() + File.separator + "minecraft")
                                && !path.getFileName().toString().endsWith(".db");
                    })
                    .forEach(path -> {
                        try {
                            Path relative = projectPath.relativize(path);
                            Path target = zipFileSystem.getPath("/" + relative.toString().replace('\\', '/'));

                            if (Files.isDirectory(path)) {
                                Files.createDirectories(target);
                            } else {
                                if (target.getParent() != null) {
                                    Files.createDirectories(target.getParent());
                                }

                                Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING);
                            }
                        } catch (Exception e) {
                            fLogger.warning(e);
                        }
                    });

            messageDispatcher.dispatch(EventMetadata.builder()
                    .destination(config().destination())
                    .sound(soundOrThrow())
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(this.name())
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(Strings.CS.replace(localization(fResolver).formatExport(), "<file>", zipFile.getFileName().toString()))
                            .build()
                    )
                    .build()
            );

            return true;
        } catch (IOException e) {
            fLogger.warning(e);
        }

        return false;
    }

    private boolean commandImport(FPlayer fPlayer, Operation operation, CommandContext<FPlayer> commandContext) {
        Path zipFile = resolveSafeProjectFile(getFilenameExported(commandContext));
        if (zipFile == null) return false;

        if (!Files.exists(zipFile)) {
            messageDispatcher.dispatch(EventMetadata.builder()
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(ModuleName.ERROR)
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(Strings.CS.replace(localization(fResolver).nullFile(), "<file>", zipFile.getFileName().toString()))
                            .build()
                    )
                    .build()
            );

            return false;
        }

        sendMessageStarting(fPlayer, operation);

        Path normalizedRoot = projectPath.toAbsolutePath().normalize();
        try (FileSystem zipFileSystem = FileSystems.newFileSystem(zipFile);
             Stream<Path> filesStream = Files.walk(zipFileSystem.getPath("/"))) {
            Path zipRoot = zipFileSystem.getPath("/");

            filesStream
                    .forEach(zipPath -> {
                        try {
                            Path relative = zipRoot.relativize(zipPath);
                            String relativeStr = relative.toString();
                            if (relativeStr.contains("..") || relativeStr.contains("\\")) {
                                fLogger.warning("Skipping unsafe zip entry: %s", relativeStr);
                                return;
                            }

                            Path target = normalizedRoot.resolve(relativeStr).normalize();
                            if (!target.startsWith(normalizedRoot)) {
                                fLogger.warning("Skipping unsafe zip entry: %s", relativeStr);
                                return;
                            }

                            if (Files.isDirectory(zipPath)) {
                                Files.createDirectories(target);
                            } else {
                                if (target.getParent() != null) {
                                    Files.createDirectories(target.getParent());
                                }

                                Files.copy(zipPath, target, StandardCopyOption.REPLACE_EXISTING);
                            }
                        } catch (Exception e) {
                            fLogger.warning(e);
                        }
                    });

            messageDispatcher.dispatch(EventMetadata.builder()
                    .destination(config().destination())
                    .sound(soundOrThrow())
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(this.name())
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(Strings.CS.replace(localization(fResolver).formatImport(), "<file>", zipFile.getFileName().toString()))
                            .build()
                    )
                    .build()
            );

            return true;
        } catch (IOException e) {
            fLogger.warning(e);
        }

        return false;
    }

    private boolean commandDatabaseExport(FPlayer fPlayer, Operation operation, CommandContext<FPlayer> commandContext) {
        Path dumpFile = resolveSafeProjectFile(getFilenameDatabase(commandContext));
        if (dumpFile == null) return false;
        if (Files.exists(dumpFile)) {
            sendMessageFile(fPlayer, localization(fPlayer).fileExist(), dumpFile);

            return false;
        }

        sendMessageStarting(fPlayer, operation);

        try {
            databaseExporter.export(dumpFile);
        } catch (Exception e) {
            fLogger.warning(e);
            sendMessageFile(fPlayer, localization(fPlayer).databaseError(), dumpFile);

            return false;
        }

        sendMessageDatabase(fPlayer, localization(fPlayer).formatDatabaseExport(), dumpFile);

        return true;
    }

    private boolean commandDatabaseImport(FPlayer fPlayer, Operation operation, CommandContext<FPlayer> commandContext) {
        Path dumpFile = resolveSafeProjectFile(getFilenameDatabase(commandContext));
        if (dumpFile == null) return false;
        if (!Files.exists(dumpFile)) {
            sendMessageFile(fPlayer, localization(fPlayer).nullFile(), dumpFile);

            return false;
        }

        sendMessageStarting(fPlayer, operation);

        try {
            databaseImporter.load(dumpFile, fileFacade.getPreInitVersion());
        } catch (Exception e) {
            fLogger.warning(e);
            sendMessageFile(fPlayer, localization(fPlayer).databaseError(), dumpFile);

            return false;
        }

        sendMessageDatabase(fPlayer, localization(fPlayer).formatDatabaseImport(), dumpFile);

        return true;
    }

    private void sendMessageFile(FPlayer fPlayer, String message, Path file) {
        messageDispatcher.dispatch(EventMetadata.builder()
                .messageContext(fResolver -> MessageContext.builder()
                        .module(ModuleName.ERROR)
                        .sender(fPlayer)
                        .receiver(fResolver)
                        .message(Strings.CS.replace(message, "<file>", file.getFileName().toString()))
                        .build()
                )
                .build()
        );
    }

    private void sendMessageDatabase(FPlayer fPlayer, String message, Path file) {
        messageDispatcher.dispatch(EventMetadata.builder()
                .destination(config().destination())
                .sound(soundOrThrow())
                .messageContext(fResolver -> MessageContext.builder()
                        .module(this.name())
                        .sender(fPlayer)
                        .receiver(fResolver)
                        .message(Strings.CS.replace(message, "<file>", file.getFileName().toString()))
                        .build()
                )
                .build()
        );
    }

    private Path resolveSafeProjectFile(String fileName) {
        if (fileName == null || fileName.isEmpty() || fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")) {
            return null;
        }

        Path normalizedRoot = projectPath.toAbsolutePath().normalize();
        Path resolved = normalizedRoot.resolve(fileName).normalize();
        if (!resolved.startsWith(normalizedRoot) || !normalizedRoot.equals(resolved.getParent())) {
            return null;
        }

        return resolved;
    }

    private String getFilenameExported(CommandContext<FPlayer> commandContext) {
        Optional<String> optionalFileName = commandContext.optional(commandModuleController.getPrompt(this, 1));
        return optionalFileName.orElse("export_" + LocalDateTime.now().format(dateTimeFormatter)) + ZIP_EXTENSION;
    }

    private String getFilenameDatabase(CommandContext<FPlayer> commandContext) {
        Optional<String> optionalFileName = commandContext.optional(commandModuleController.getPrompt(this, 1));
        return optionalFileName.orElse("database_" + LocalDateTime.now().format(dateTimeFormatter)) + JSON_EXTENSION;
    }

    private void sendMessageStarting(FPlayer fPlayer, Operation operation) {
        messageDispatcher.dispatch(EventMetadata.builder()
                .destination(config().destination())
                .messageContext(fResolver -> MessageContext.builder()
                        .module(this.name())
                        .sender(fPlayer)
                        .receiver(fResolver)
                        .message(Strings.CS.replace(localization(fPlayer).formatStarting(), "<type>", operation.name().toLowerCase()))
                        .build()
                )
                .build()
        );
    }

    private Operation getOperation(CommandContext<FPlayer> commandContext) {
        String type = commandModuleController.getArgument(this, commandContext, 0);
        return getOperation(type);
    }

    private Operation getOperation(String type) {
        return Arrays.stream(Operation.values())
                .filter(operation -> operation.name().equalsIgnoreCase(type))
                .findAny()
                .orElse(Operation.RELOAD);
    }

    private void enableSpark() {
        SparkServer server = sparkServer.get();
        if (!server.isEnable()) {
            server.onEnable();
        }
    }

    private @NonNull BlockingSuggestionProvider<FPlayer> typeSuggestion() {
        return (_, _) -> Arrays.stream(Operation.values())
                .map(operation -> Suggestion.suggestion(operation.name().toLowerCase()))
                .toList();
    }

    private @NonNull BlockingSuggestionProvider<FPlayer> fileSuggestion() {
        return (commandContext, _) -> {
            Optional<String> optionalType = commandContext.optional(commandModuleController.getPrompt(this, 0));

            List<Suggestion> suggestions = switch (optionalType.map(this::getOperation).orElse(Operation.RELOAD)) {
                case IMPORT -> suggestionCache.get(ZIP_EXTENSION, this::findFiles);
                case DATABASE_IMPORT -> suggestionCache.get(JSON_EXTENSION, this::findFiles);
                default -> List.of();
            };

            return suggestions;
        };
    }

    private List<Suggestion> findFiles(String extension) {
        try (Stream<Path> filesStream = Files.list(projectPath)) {
            return filesStream
                    .filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(fileName -> Strings.CI.endsWith(fileName, extension))
                    .map(fileName -> fileName.substring(0, fileName.length() - extension.length()))
                    .map(Suggestion::suggestion)
                    .toList();
        } catch (IOException e) {
            fLogger.warning(e);

            return List.of();
        }
    }

    private void loadSparkLibrary(LibraryResolver libraryResolver) {
        libraryResolver.loadLibrary(Library.builder()
                .groupId("com{}sparkjava")
                .artifactId("spark-core")
                .version(BuildConfig.SPARK_VERSION)
                .repository(BuildConfig.MAVEN_REPOSITORY)
                .resolveTransitiveDependencies(true)
                .relocate(Relocation.builder()
                        .pattern("spark")
                        .relocatedPattern(BuildConfig.RELOCATED_PATTERN + ".spark")
                        .build()
                )
                .build()
        );
    }

    public enum Operation {

        DUMP,
        EDITOR,
        EXPORT,
        EXPORT_ALL,
        RELOAD,
        IMPORT,
        DATABASE_EXPORT,
        DATABASE_IMPORT

    }
}