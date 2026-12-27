package com.mitosv.cinematic.client;

import com.mitosv.cinematic.Cinematic;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

@Mod.EventBusSubscriber(modid = Cinematic.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ClientHandler {
    public static final KeyMapping EXIT_KEY = new KeyMapping("key.cinematic.exit",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.category.cinematic");

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(EXIT_KEY);
    }

    /** Accepts a file inside the "video" folder or a direct http(s) link. */
    public static void open(String file, int volume) {
        try {
            URI uri;
            if (file.startsWith("http://") || file.startsWith("https://")) {
                uri = URI.create(file);
            } else {
                Path dir = Cinematic.videoDir().toAbsolutePath().normalize();
                Path path = dir.resolve(file).normalize();
                if (!path.startsWith(dir) || !Files.isRegularFile(path)) {
                    message("Vídeo não encontrado: " + file);
                    return;
                }
                uri = path.toUri();
            }
            Minecraft.getInstance().setScreen(new VideoScreen(uri, volume));
        } catch (IllegalArgumentException e) {
            message("Link ou nome de arquivo inválido: " + file);
        }
    }

    private static void message(String text) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.sendSystemMessage(net.minecraft.network.chat.Component.literal(text));
    }
}
