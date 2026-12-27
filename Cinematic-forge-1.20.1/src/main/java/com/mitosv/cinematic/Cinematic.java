package com.mitosv.cinematic;

import com.mitosv.cinematic.command.CinematicCommand;
import com.mitosv.cinematic.network.Network;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Mod(Cinematic.MOD_ID)
public class Cinematic {
    public static final String MOD_ID = "cinematic";

    public Cinematic() {
        try {
            Files.createDirectories(videoDir());
        } catch (IOException e) {
            throw new RuntimeException("Could not create video folder", e);
        }
        Network.register();
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> CinematicCommand.register(e.getDispatcher()));
    }

    public static Path videoDir() {
        return FMLPaths.GAMEDIR.get().resolve("video");
    }
}
