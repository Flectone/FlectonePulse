package net.flectone.pulse.platform.sender;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.sound.SoundCategory;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntitySoundEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSoundEffect;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.config.setting.PermissionSetting;
import net.flectone.pulse.model.entity.FEntity;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.Pair;
import net.flectone.pulse.model.value.Sound;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.service.FPlayerService;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class MinecraftSoundPlayer implements SoundPlayer {

    private final FPlayerService fPlayerService;
    private final PlatformPlayerAdapter platformPlayerAdapter;
    private final MinecraftPacketSender packetSender;
    private final MinecraftPacketProvider packetProvider;
    private final PermissionChecker permissionChecker;

    @Override
    public void play(Pair<Sound, PermissionSetting> soundPermission, FEntity sender, FPlayer receiver) {
        if (soundPermission == null) return;

        Sound sound = soundPermission.getLeft();
        if (sound == null || !sound.enable()) return;
        if (!permissionChecker.check(sender, soundPermission.getRight())) return;

        if (packetProvider.getServerVersion().isOlderThan(ServerVersion.V_1_14)) {
            PlatformPlayerAdapter.Coordinates coordinates = platformPlayerAdapter.getCoordinates(receiver.uuid());
            if (coordinates == null) return;

            packetSender.send(receiver, new WrapperPlayServerSoundEffect(
                    Sounds.getByNameOrCreate(sound.name()),
                    SoundCategory.valueOf(sound.category()),
                    new Vector3i((int) Math.floor(coordinates.x() * 8), (int) Math.floor(coordinates.y() * 8), (int) Math.floor(coordinates.z() * 8)),
                    sound.volume(),
                    sound.pitch()
            ));
            return;
        }

        packetSender.send(receiver, new WrapperPlayServerEntitySoundEffect(
                Sounds.getByNameOrCreate(sound.name()),
                SoundCategory.valueOf(sound.category()),
                platformPlayerAdapter.getEntityId(receiver.uuid()),
                sound.volume(),
                sound.pitch()
        ));
    }

    public void play(Pair<Sound, PermissionSetting> soundPermission, FPlayer sender, Vector3i vector3i) {
        if (soundPermission == null) return;

        Sound sound = soundPermission.getLeft();
        if (sound == null || !sound.enable()) return;
        if (!permissionChecker.check(sender, soundPermission.getRight())) return;

        fPlayerService.getOnlineFPlayers().stream()
                .filter(fReceiver -> {
                    double distance = platformPlayerAdapter.distance(sender, fReceiver);
                    return distance >= 0 && distance <= 16;
                })
                .forEach(fReceiver -> packetSender.send(fReceiver, new WrapperPlayServerSoundEffect(
                        Sounds.getByNameOrCreate(sound.name()),
                        SoundCategory.valueOf(sound.category()),
                        vector3i.multiply(8),
                        sound.volume(),
                        sound.pitch()
                )));
    }

}
