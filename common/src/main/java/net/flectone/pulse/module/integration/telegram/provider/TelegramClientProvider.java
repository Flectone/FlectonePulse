package net.flectone.pulse.module.integration.telegram.provider;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Integration;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.integration.telegram.TelegramModule;
import net.flectone.pulse.module.integration.telegram.model.TelegramClient;
import net.flectone.pulse.resolver.SystemVariableResolver;
import net.flectone.pulse.util.random.RandomGenerator;
import okhttp3.ConnectionPool;
import okhttp3.Credentials;
import okhttp3.Dispatcher;
import okhttp3.OkHttpClient;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.meta.api.methods.GetMe;

import java.lang.reflect.Field;
import java.net.*;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class TelegramClientProvider {

    private final TelegramModule telegramModule;
    private final SystemVariableResolver systemVariableResolver;
    private final RandomGenerator randomGenerator;
    private final FLogger fLogger;

    private volatile TelegramClient telegramClient;
    private volatile TelegramBotsLongPollingApplication application;
    private volatile ScheduledExecutorService pollingExecutor;
    private volatile OkHttpClient httpClient;

    @Nullable
    public TelegramClient create() {
        dispose();

        String token = systemVariableResolver.substituteEnvVars(telegramModule.config().token());
        if (StringUtils.isEmpty(token)) return null;

        try {
            httpClient = createHttpClient();

            // create client
            OkHttpTelegramClient client = new OkHttpTelegramClient(httpClient, token);

            // create application
            application = new TelegramBotsLongPollingApplication();

            // due to jackson relocation, we can't use the constructor with the OkHttpClient change, so we do it via reflection
            // waiting for https://github.com/rubenlagus/TelegramBots/pull/1583
            Field okHttpClientCreatorField = TelegramBotsLongPollingApplication.class.getDeclaredField("okHttpClientCreator");
            okHttpClientCreatorField.setAccessible(true);
            okHttpClientCreatorField.set(application, (Supplier<OkHttpClient>) () -> httpClient);

            pollingExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "FlectonePulse-telegram-polling");
                thread.setDaemon(true);
                return thread;
            });

            Field executorSupplierField = TelegramBotsLongPollingApplication.class.getDeclaredField("executorSupplier");
            executorSupplierField.setAccessible(true);
            executorSupplierField.set(application, (Supplier<ScheduledExecutorService>) () -> pollingExecutor);

            long id = client.execute(new GetMe()).getId();

            FPlayer fPlayer = FPlayer.builder()
                    .id(randomGenerator.nextInt(Integer.MIN_VALUE, -1))
                    .name(telegramModule.localization(FPlayer.UNKNOWN).senderName())
                    .uuid(UUID.randomUUID())
                    .type(FPlayer.INTEGRATION_TYPE)
                    .build();

            telegramClient = new TelegramClient(
                    token,
                    fPlayer,
                    client,
                    application,
                    id
            );

        } catch (Exception e) {
            dispose();
            fLogger.warning(e);
        }

        return telegramClient;
    }

    @Nullable
    public TelegramClient get() {
        return telegramClient;
    }

    public void dispose() {
        telegramClient = null;

        TelegramBotsLongPollingApplication currentApplication = application;
        if (currentApplication != null) {
            application = null;

            try {
                currentApplication.close();
            } catch (Exception _) {
                // just ignore
            }
        }

        ScheduledExecutorService currentExecutor = pollingExecutor;
        if (currentExecutor != null) {
            pollingExecutor = null;

            currentExecutor.shutdownNow();

            try {
                currentExecutor.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }

        OkHttpClient currentHttpClient = httpClient;
        if (currentHttpClient != null) {
            httpClient = null;

            currentHttpClient.dispatcher().cancelAll();
            currentHttpClient.connectionPool().evictAll();
            currentHttpClient.dispatcher().executorService().shutdown();

            try {
                if (!currentHttpClient.dispatcher().executorService().awaitTermination(5, TimeUnit.SECONDS)) {
                    currentHttpClient.dispatcher().executorService().shutdownNow();
                }
            } catch (InterruptedException _) {
                currentHttpClient.dispatcher().executorService().shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    @NonNull
    private OkHttpClient createHttpClient() {
        Dispatcher dispatcher = new Dispatcher();
        dispatcher.setMaxRequests(100);
        dispatcher.setMaxRequestsPerHost(100);

        OkHttpClient.Builder builder = new OkHttpClient()
                .newBuilder()
                .dispatcher(dispatcher)
                .connectionPool(new ConnectionPool(
                        100,
                        75,
                        TimeUnit.SECONDS
                ))
                .readTimeout(100, TimeUnit.SECONDS)
                .writeTimeout(70, TimeUnit.SECONDS)
                .connectTimeout(75, TimeUnit.SECONDS);

        Integration.Proxy proxy = telegramModule.config().proxy();
        if (proxy.type() == Proxy.Type.DIRECT) {
            return builder.build();
        }

        InetSocketAddress socketAddress = new InetSocketAddress(proxy.host(), proxy.port());
        builder.proxy(new Proxy(proxy.type(), socketAddress));

        if (StringUtils.isNotEmpty(proxy.user()) && StringUtils.isNotEmpty(proxy.password())) {
            if (proxy.type() == Proxy.Type.HTTP) {
                builder.proxyAuthenticator((_, response) ->
                        response.request().newBuilder()
                                .header("Proxy-Authorization", Credentials.basic(
                                        systemVariableResolver.substituteEnvVars(proxy.user()),
                                        systemVariableResolver.substituteEnvVars(proxy.password())
                                ))
                                .build()
                );
            } else {
                Authenticator.setDefault(new Authenticator() {

                    private final PasswordAuthentication passwordAuthentication = new PasswordAuthentication(
                            systemVariableResolver.substituteEnvVars(proxy.user()),
                            systemVariableResolver.substituteEnvVars(proxy.password()).toCharArray()
                    );

                    @Override
                    public PasswordAuthentication requestPasswordAuthenticationInstance(String host,
                                                                                        InetAddress addr,
                                                                                        int port,
                                                                                        String protocol,
                                                                                        String prompt,
                                                                                        String scheme,
                                                                                        URL url,
                                                                                        RequestorType reqType) {
                        if (proxy.host().equalsIgnoreCase(host) && proxy.port() == port) {
                            return passwordAuthentication;
                        }

                        return null;
                    }
                });
            }
        }

        return builder.build();
    }

}
