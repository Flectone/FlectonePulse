package net.flectone.pulse.platform.proxy;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.pubsub.StatefulRedisPubSubConnection;
import io.lettuce.core.pubsub.api.async.RedisPubSubAsyncCommands;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Config;
import net.flectone.pulse.constant.DatabaseType;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.listener.proxy.RedisProxyListener;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FEntity;
import net.flectone.pulse.resolver.SystemVariableResolver;
import net.flectone.pulse.util.LazyInstance;
import org.jspecify.annotations.NonNull;

import java.nio.charset.StandardCharsets;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class RedisProxy implements Proxy {

    private final FileFacade fileFacade;
    private final FLogger fLogger;
    private final LazyInstance<RedisProxyListener> redisListener;
    private final SystemVariableResolver systemVariableResolver;

    private volatile RedisClient redisClient;
    private volatile StatefulRedisPubSubConnection<byte[], byte[]> pubSubConnection;
    private volatile StatefulRedisConnection<byte[], byte[]> publishConnection;

    public Config.Proxy.Redis config() {
        return fileFacade.config().proxy().redis();
    }

    @Override
    public boolean isEnable() {
        StatefulRedisPubSubConnection<byte[], byte[]> currentPubSub = this.pubSubConnection;
        StatefulRedisConnection<byte[], byte[]> currentPublish = this.publishConnection;

        return config().enable()
                && isServerDatabase()
                && currentPubSub != null && currentPubSub.isOpen()
                && currentPublish != null && currentPublish.isOpen();
    }

    @Override
    public void onEnable() {
        onDisable();
        if (!isServerDatabase()) return;

        RedisURI.Builder uriBuilder = RedisURI.builder()
                .withHost(config().host())
                .withPort(config().port())
                .withSsl(config().ssl());

        if (!config().password().isEmpty()) {
            String password = systemVariableResolver.substituteEnvVars(config().password());
            if (!config().user().isEmpty()) {
                uriBuilder.withAuthentication(
                        systemVariableResolver.substituteEnvVars(config().user()),
                        password
                );
            } else {
                uriBuilder.withPassword(password.toCharArray());
            }
        }

        try {
            this.redisClient = RedisClient.create(uriBuilder.build());
            this.pubSubConnection = redisClient.connectPubSub(new ByteArrayCodec());
            this.publishConnection = redisClient.connect(new ByteArrayCodec());

            pubSubConnection.addListener(redisListener.get());

            RedisPubSubAsyncCommands<byte[], byte[]> async = pubSubConnection.async();
            for (ModuleName tag : ModuleName.values()) {
                async.subscribe(tag.name().getBytes(StandardCharsets.UTF_8));
            }

            fLogger.info("Redis (Lettuce) connected");
        } catch (Exception e) {
            fLogger.warning("Redis connection failed", e);
            onDisable();
        }
    }

    @Override
    public void onDisable() {
        StatefulRedisConnection<byte[], byte[]> currentPublish = this.publishConnection;
        this.publishConnection = null;
        if (currentPublish != null) {
            try {
                currentPublish.close();
            } catch (Exception e) {
                fLogger.warning(e);
            }
        }

        StatefulRedisPubSubConnection<byte[], byte[]> currentPubSub = this.pubSubConnection;
        this.pubSubConnection = null;
        if (currentPubSub != null) {
            try {
                currentPubSub.close();
            } catch (Exception e) {
                fLogger.warning(e);
            }
        }

        RedisClient currentClient = this.redisClient;
        this.redisClient = null;
        if (currentClient != null) {
            try {
                currentClient.shutdown();
            } catch (Exception e) {
                fLogger.warning(e);
            }
        }
    }

    @Override
    public boolean sendMessage(@NonNull FEntity sender, @NonNull ModuleName tag, byte @NonNull [] message) {
        if (tag == ModuleName.PLAYER_CONNECTED) return false;
        if (!isEnable()) return false;

        StatefulRedisConnection<byte[], byte[]> currentPublish = this.publishConnection;
        if (currentPublish == null || !currentPublish.isOpen()) return false;

        currentPublish.async().publish(
                tag.name().getBytes(StandardCharsets.UTF_8),
                message
        );

        return true;
    }

    private boolean isServerDatabase() {
        DatabaseType database = fileFacade.config().database().type();
        return database == DatabaseType.MYSQL
                || database == DatabaseType.MARIADB
                || database == DatabaseType.POSTGRESQL;
    }
}