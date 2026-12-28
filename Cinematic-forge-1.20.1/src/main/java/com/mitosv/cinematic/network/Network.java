package com.mitosv.cinematic.network;

import com.mitosv.cinematic.Cinematic;
import com.mitosv.cinematic.client.ClientHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;

/**
 * Links are played directly. Files in the server's "video" folder are
 * offered to the client, which downloads them once into "video/cache".
 */
public class Network {
    private static final String VERSION = "2";
    private static final int CHUNK = 32 * 1024;
    private static final int CHUNKS_PER_TICK = 4; // about 2.5 MB/s per player
    private static final long MAX_SIZE = 200L * 1024 * 1024;

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(Cinematic.MOD_ID, "networking"), () -> VERSION, VERSION::equals, VERSION::equals);

    public record PlayVideo(String file, int volume) {}
    public record Offer(String file, long size, long stamp, int volume) {}
    public record Request(String file) {}
    public record Chunk(String file, long offset, byte[] data) {}

    private static class Transfer {
        String file;
        Path path;
        long offset;
    }

    // server side only
    private static final Map<UUID, Set<String>> OFFERED = new HashMap<>();
    private static final Map<UUID, Transfer> TRANSFERS = new HashMap<>();

    public static void register() {
        CHANNEL.registerMessage(0, PlayVideo.class,
                (msg, buf) -> { buf.writeUtf(msg.file()); buf.writeInt(msg.volume()); },
                buf -> new PlayVideo(buf.readUtf(), buf.readInt()),
                (msg, ctx) -> {
                    ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                            () -> () -> ClientHandler.open(msg.file(), msg.volume())));
                    ctx.get().setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));

        CHANNEL.registerMessage(1, Offer.class,
                (msg, buf) -> {
                    buf.writeUtf(msg.file());
                    buf.writeLong(msg.size());
                    buf.writeLong(msg.stamp());
                    buf.writeInt(msg.volume());
                },
                buf -> new Offer(buf.readUtf(), buf.readLong(), buf.readLong(), buf.readInt()),
                (msg, ctx) -> {
                    ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                            () -> () -> ClientSide.offer(msg)));
                    ctx.get().setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));

        CHANNEL.registerMessage(2, Request.class,
                (msg, buf) -> buf.writeUtf(msg.file()),
                buf -> new Request(buf.readUtf()),
                (msg, ctx) -> {
                    ServerPlayer player = ctx.get().getSender();
                    ctx.get().enqueueWork(() -> startTransfer(player, msg.file()));
                    ctx.get().setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_SERVER));

        CHANNEL.registerMessage(3, Chunk.class,
                (msg, buf) -> { buf.writeUtf(msg.file()); buf.writeLong(msg.offset()); buf.writeByteArray(msg.data()); },
                buf -> new Chunk(buf.readUtf(), buf.readLong(), buf.readByteArray(CHUNK)),
                (msg, ctx) -> {
                    ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                            () -> () -> ClientSide.chunk(msg)));
                    ctx.get().setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));

        MinecraftForge.EVENT_BUS.addListener(Network::tick);
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            OFFERED.remove(e.getEntity().getUUID());
            TRANSFERS.remove(e.getEntity().getUUID());
        });
    }

    private static void sendTo(ServerPlayer player, Object msg) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), msg);
    }

    /** Returns the file only if it sits directly inside the video folder. */
    private static Path serverFile(String file) {
        try {
            Path dir = Cinematic.videoDir().toAbsolutePath().normalize();
            Path path = dir.resolve(file).normalize();
            return dir.equals(path.getParent()) && Files.isRegularFile(path) ? path : null;
        } catch (InvalidPathException e) {
            return null;
        }
    }

    public static void send(ServerPlayer player, String file, int volume) {
        if (file.startsWith("http://") || file.startsWith("https://")) {
            sendTo(player, new PlayVideo(file, volume));
            return;
        }
        Path path = serverFile(file);
        try {
            if (path == null || Files.size(path) > MAX_SIZE) {
                player.sendSystemMessage(Component.literal("Vídeo indisponível (não existe ou passa de 200 MB): " + file));
                return;
            }
            OFFERED.computeIfAbsent(player.getUUID(), id -> new HashSet<>()).add(file);
            sendTo(player, new Offer(file, Files.size(path), Files.getLastModifiedTime(path).toMillis(), volume));
        } catch (IOException e) {
            player.sendSystemMessage(Component.literal("Erro ao ler o vídeo: " + file));
        }
    }

    private static void startTransfer(ServerPlayer player, String file) {
        if (player == null || !OFFERED.getOrDefault(player.getUUID(), Set.of()).contains(file)) return;
        Transfer transfer = new Transfer();
        transfer.file = file;
        transfer.path = serverFile(file);
        if (transfer.path != null) TRANSFERS.put(player.getUUID(), transfer);
    }

    private static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var iterator = TRANSFERS.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(entry.getKey());
            Transfer t = entry.getValue();
            if (player == null) { iterator.remove(); continue; }
            try (RandomAccessFile in = new RandomAccessFile(t.path.toFile(), "r")) {
                for (int i = 0; i < CHUNKS_PER_TICK && t.offset < in.length(); i++) {
                    byte[] data = new byte[(int) Math.min(CHUNK, in.length() - t.offset)];
                    in.seek(t.offset);
                    in.readFully(data);
                    sendTo(player, new Chunk(t.file, t.offset, data));
                    t.offset += data.length;
                }
                if (t.offset >= in.length()) iterator.remove();
            } catch (IOException e) {
                iterator.remove();
            }
        }
    }

    /** Only loaded on the client. */
    private static class ClientSide {
        private static Offer current;
        private static long received;

        private static Path cache(String name) throws IOException {
            Path dir = Cinematic.videoDir().resolve("cache").toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path path = dir.resolve(name).normalize();
            if (!dir.equals(path.getParent())) throw new IOException("Invalid file name");
            return path;
        }

        static void offer(Offer offer) {
            try {
                Path file = cache(offer.file());
                if (Files.isRegularFile(file) && Files.size(file) == offer.size()
                        && Files.getLastModifiedTime(file).toMillis() / 1000 == offer.stamp() / 1000) {
                    ClientHandler.open("cache/" + offer.file(), offer.volume());
                    return;
                }
                Files.deleteIfExists(cache(offer.file() + ".part"));
                current = offer;
                received = 0;
                CHANNEL.sendToServer(new Request(offer.file()));
                status("Baixando vídeo...");
            } catch (IOException | InvalidPathException e) {
                status("Erro ao preparar o download");
            }
        }

        static void chunk(Chunk chunk) {
            if (current == null || !current.file().equals(chunk.file()) || chunk.offset() != received
                    || received + chunk.data().length > current.size()) return;
            try {
                Path part = cache(chunk.file() + ".part");
                Files.write(part, chunk.data(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                received += chunk.data().length;
                status("Baixando vídeo: " + (received * 100 / current.size()) + "%");
                if (received == current.size()) {
                    Path file = cache(chunk.file());
                    Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
                    Files.setLastModifiedTime(file, FileTime.fromMillis(current.stamp()));
                    int volume = current.volume();
                    current = null;
                    ClientHandler.open("cache/" + chunk.file(), volume);
                }
            } catch (IOException e) {
                current = null;
                status("Erro ao salvar o vídeo");
            }
        }

        private static void status(String text) {
            var player = Minecraft.getInstance().player;
            if (player != null) player.displayClientMessage(Component.literal(text), true);
        }
    }
}
