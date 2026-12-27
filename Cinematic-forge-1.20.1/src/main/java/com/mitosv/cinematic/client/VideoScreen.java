package com.mitosv.cinematic.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;
import org.watermedia.api.player.videolan.VideoPlayer;

import java.net.URI;

public class VideoScreen extends Screen {
    private final URI uri;
    private final int volume;
    private VideoPlayer player;
    private boolean volumeSet;

    public VideoScreen(URI uri, int volume) {
        super(Component.empty());
        this.uri = uri;
        this.volume = volume;
    }

    @Override
    protected void init() {
        if (player != null) return; // init() runs again when the window is resized
        minecraft.getSoundManager().pause();
        player = new VideoPlayer(minecraft);
        player.start(uri);
    }

    @Override
    public void tick() {
        if (player == null) return;
        if (!volumeSet && player.isPlaying()) {
            player.setVolume(volume);
            volumeSet = true;
        }
        if (player.isEnded() || player.isBroken()) onClose();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xFF000000);
        if (player == null) return;
        int texture = player.texture();
        if (texture <= 0) return;

        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.setShaderTexture(0, texture);
        Matrix4f matrix = graphics.pose().last().pose();
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buffer.vertex(matrix, 0, height, 0).uv(0, 1).endVertex();
        buffer.vertex(matrix, width, height, 0).uv(1, 1).endVertex();
        buffer.vertex(matrix, width, 0, 0).uv(1, 0).endVertex();
        buffer.vertex(matrix, 0, 0, 0).uv(0, 0).endVertex();
        BufferUploader.drawWithShader(buffer.end());
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ClientHandler.EXIT_KEY.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        if (player != null) {
            player.release();
            player = null;
            minecraft.getSoundManager().resume();
        }
    }
}
