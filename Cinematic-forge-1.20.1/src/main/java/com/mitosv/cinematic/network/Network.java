package com.mitosv.cinematic.network;

import com.mitosv.cinematic.Cinematic;
import com.mitosv.cinematic.client.ClientHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

public class Network {
    private static final String VERSION = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(Cinematic.MOD_ID, "networking"), () -> VERSION, VERSION::equals, VERSION::equals);

    public record PlayVideo(String file, int volume) {}

    public static void register() {
        CHANNEL.registerMessage(0, PlayVideo.class,
                (PlayVideo msg, FriendlyByteBuf buf) -> {
                    buf.writeUtf(msg.file());
                    buf.writeInt(msg.volume());
                },
                buf -> new PlayVideo(buf.readUtf(), buf.readInt()),
                (msg, context) -> {
                    context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                            () -> () -> ClientHandler.open(msg.file(), msg.volume())));
                    context.get().setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void send(ServerPlayer player, String file, int volume) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PlayVideo(file, volume));
    }
}
