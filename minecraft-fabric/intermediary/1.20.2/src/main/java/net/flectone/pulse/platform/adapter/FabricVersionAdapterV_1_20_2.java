package net.flectone.pulse.platform.adapter;

import com.google.inject.Singleton;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import io.netty.channel.Channel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.UUID;

@Singleton
public class FabricVersionAdapterV_1_20_2 extends FabricVersionAdapterV_1_19_4 {

    private volatile @Nullable Method performPrefixedCommandMethod;

    @Override
    public void performCommand(MinecraftServer server, CommandSourceStack source, String command) {
        Method method = performPrefixedCommandMethod;
        if (method == null) {
            try {
                super.performCommand(server, source, command);
                return;
            } catch (NoSuchMethodError _) {
                for (Method candidate : Commands.class.getMethods()) {
                    Class<?>[] params = candidate.getParameterTypes();
                    if (params.length == 2 && params[0] == CommandSourceStack.class && params[1] == String.class) {
                        method = candidate;
                        performPrefixedCommandMethod = candidate;
                        break;
                    }
                }
            }
        }

        if (method != null) {
            try {
                method.invoke(server.getCommands(), source, command);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Failed to execute command", e);
            }
        }
    }

    @Override
    public Channel getChannel(ServerPlayer player) {
        return player.connection.connection.channel;
    }

    @Override
    public int getPing(ServerPlayer player) {
        return player.connection.latency();
    }

    @Override
    public void disconnect(ServerPlayer player, String message) {
        player.connection.disconnect(literal(message));
    }

    @Override
    public @Nullable GameProfile getProfile(ServerLoginPacketListenerImpl listener) {
        return listener.authenticatedProfile;
    }

    @Override
    public boolean isAcceptingMessages(ServerLoginPacketListenerImpl listener) {
        return listener.isAcceptingMessages();
    }

    @Override
    public UUID getId(GameProfile profile) {
        return profile.getId();
    }

    @Override
    public String getName(GameProfile profile) {
        return profile.getName();
    }

    @Override
    public PropertyMap getProperties(GameProfile profile) {
        return profile.getProperties();
    }

    @Override
    public String getValue(Property property) {
        return property.value();
    }

    @Override
    public String getSignature(Property property) {
        return property.signature();
    }

    @Override
    public @Nullable String getLanguage(ServerPlayer player) {
        return player.clientInformation().language();
    }

    @Override
    public ServerLevel getLevel(ServerPlayer player) {
        return player.serverLevel();
    }

    @Override
    public String getWorldName(ServerPlayer player) {
        return getLevel(player).dimension().location().getPath();
    }

    @Override
    public @Nullable Entity getEntity(ServerLevel serverLevel, UUID uuid) {
        return serverLevel.getEntity(uuid);
    }

}
