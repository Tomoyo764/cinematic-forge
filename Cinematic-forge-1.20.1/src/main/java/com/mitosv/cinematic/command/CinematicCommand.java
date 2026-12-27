package com.mitosv.cinematic.command;

import com.mitosv.cinematic.Cinematic;
import com.mitosv.cinematic.network.Network;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;

import java.io.File;

public class CinematicCommand {
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("cinematic")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("target", EntityArgument.players())
                        .then(Commands.argument("volume", IntegerArgumentType.integer(0, 200))
                                .then(Commands.argument("file", StringArgumentType.greedyString())
                                        .suggests((context, builder) -> {
                                            String[] files = new File(Cinematic.videoDir().toString()).list();
                                            return SharedSuggestionProvider.suggest(files == null ? new String[0] : files, builder);
                                        })
                                        .executes(context -> {
                                            String file = StringArgumentType.getString(context, "file");
                                            int volume = IntegerArgumentType.getInteger(context, "volume");
                                            var players = EntityArgument.getPlayers(context, "target");
                                            for (ServerPlayer player : players) Network.send(player, file, volume);
                                            return players.size();
                                        })))));
    }
}
