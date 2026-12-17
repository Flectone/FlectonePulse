package net.flectone.pulse.module.command.spy.listener;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.event.UserDisconnectEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTList;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.*;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenWindow;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.PlatformType;
import net.flectone.pulse.module.command.spy.SpyModule;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class MinecraftPacketSpyListener implements PacketListener {

    private final Map<UUID, String> anvilPlayers = new ConcurrentHashMap<>();

    private final SpyModule spyModule;
    private final MinecraftPacketProvider packetProvider;
    private final ModuleController moduleController;
    private final PlatformServerAdapter platformServerAdapter;

    @Override
    public void onUserDisconnect(UserDisconnectEvent event) {
        if (event.getUser() == null) return;

        UUID uuid = event.getUser().getUUID();
        if (uuid == null) return;

        anvilPlayers.remove(uuid);
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.getUser() == null || event.getUser().getUUID() == null) return;

        UUID uuid = event.getUser().getUUID();
        if (event.getPacketType() == PacketType.Play.Server.OPEN_WINDOW) {
            WrapperPlayServerOpenWindow wrapperPlayServerOpenWindow = new WrapperPlayServerOpenWindow(event);

            int windowType = wrapperPlayServerOpenWindow.getType();
            int anvilType = packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_20_3) ? 8 : 7;
            if (windowType != anvilType && windowType != 0) return;

            if (windowType == anvilType || (wrapperPlayServerOpenWindow.getLegacyType() != null && wrapperPlayServerOpenWindow.getLegacyType().toLowerCase(Locale.ROOT).contains("anvil"))) {
                anvilPlayers.put(uuid, "");
            }
            return;
        }

        if (event.getPacketType() == PacketType.Play.Server.CLOSE_WINDOW) {
            anvilPlayers.remove(uuid);
        }
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getUser() == null || event.getUser().getUUID() == null) return;

        UUID player = event.getUser().getUUID();
        switch (event.getPacketType()) {
            case PacketType.Play.Client.CHAT_COMMAND -> {
                WrapperPlayClientChatCommand wrapperPlayClientChatCommand = new WrapperPlayClientChatCommand(event);
                spyModule.checkCommand(player, wrapperPlayClientChatCommand.getCommand());
            }
            case PacketType.Play.Client.CHAT_COMMAND_UNSIGNED -> {
                WrapperPlayClientChatCommandUnsigned wrapperPlayClientChatCommandUnsigned = new WrapperPlayClientChatCommandUnsigned(event);
                spyModule.checkCommand(player, wrapperPlayClientChatCommandUnsigned.getCommand());
            }
            case PacketType.Play.Client.CHAT_MESSAGE -> {
                WrapperPlayClientChatMessage wrapperPlayClientChatMessage = new WrapperPlayClientChatMessage(event);

                String message = wrapperPlayClientChatMessage.getMessage();
                if (message.startsWith("/")) {
                    spyModule.checkCommand(player, message);
                } else if (!moduleController.isEnable(ModuleName.MESSAGE_CHAT) && platformServerAdapter.getPlatformType() != PlatformType.BUKKIT) {
                    spyModule.checkChat(player, message, List.of());
                }
            }
            case PacketType.Play.Client.EDIT_BOOK -> {
                WrapperPlayClientEditBook wrapperPlayClientEditBook = new WrapperPlayClientEditBook(event);

                ItemStack itemStack = wrapperPlayClientEditBook.getItemStack();
                if (itemStack == null) {
                    spyModule.checkBook(player, wrapperPlayClientEditBook.getTitle(), wrapperPlayClientEditBook.getPages());
                } else {
                    NBTCompound nbtCompound = itemStack.getNBT();
                    if (nbtCompound != null) {
                        String title = nbtCompound.getStringTagValueOrNull("title");

                        List<String> pages = new ArrayList<>();
                        NBTList<NBTString> pagesTag = nbtCompound.getStringListTagOrNull("pages");
                        if (pagesTag != null) {
                            for (NBTString page : pagesTag.getTags()) {
                                pages.add(page.getValue());
                            }
                        }

                        spyModule.checkBook(player, title, pages);
                    }
                }
            }
            case PacketType.Play.Client.UPDATE_SIGN -> {
                WrapperPlayClientUpdateSign wrapperPlayClientUpdateSign = new WrapperPlayClientUpdateSign(event);
                spyModule.checkSign(player, wrapperPlayClientUpdateSign.getTextLines());
            }
            case PacketType.Play.Client.NAME_ITEM -> {
                WrapperPlayClientNameItem wrapperPlayClientNameItem = new WrapperPlayClientNameItem(event);
                String itemName = wrapperPlayClientNameItem.getItemName();
                if (itemName != null && anvilPlayers.containsKey(player)) {
                    anvilPlayers.put(player, itemName);
                }
            }
            case PacketType.Play.Client.CLICK_WINDOW -> {
                WrapperPlayClientClickWindow wrapperPlayClientClickWindow = new WrapperPlayClientClickWindow(event);
                if (wrapperPlayClientClickWindow.getSlot() != 2) return;

                String itemName = anvilPlayers.replace(player, "");
                if (StringUtils.isEmpty(itemName)) return;

                spyModule.checkAnvil(player, itemName);
            }
            case PacketType.Play.Client.CLOSE_WINDOW -> anvilPlayers.remove(player);
            default -> {
                // nothing to check
            }
        }

    }
}
