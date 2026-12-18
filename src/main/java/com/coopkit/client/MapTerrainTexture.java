package com.coopkit.client;

import com.coopkit.map.SharedMapChunk;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

/** Rasters just the viewport and keeps its upload stable while turning or moving within an anchor cell. */
final class MapTerrainTexture {
    private static final int EMPTY = 0xFF14100A; // NativeImage uses ABGR.
    private static final int MAX_SIDE = 2048;
    private final String name;
    private NativeImage pixels;
    private GpuTexture texture;
    private GpuTextureView textureView;
    private int originX;
    private int originZ;
    private int stride;
    private long revision = -1;
    private boolean cave;
    private int alpha;

    MapTerrainTexture(String name) {
        this.name = name;
    }

    void render(Minecraft mc, GuiGraphicsExtractor graphics, MapView view, boolean cave, int alpha) {
        int width = view.right() - view.left();
        int height = view.bottom() - view.top();
        int diagonal = (int) Math.ceil(Math.hypot(width, height));
        int spanX = view.rotating() ? diagonal : width;
        int spanZ = view.rotating() ? diagonal : height;
        int step = 1;
        while (step * view.scale() <= 0.5 || Math.max(spanX, spanZ) / (step * view.scale()) > MAX_SIDE - 64) {
            step *= 2;
        }
        int columns = roundedSize(spanX, view.scale(), step);
        int rows = roundedSize(spanZ, view.scale(), step);
        int anchor = Math.max(16, step * 4);
        int x = Math.floorDiv(Mth.floor(view.x()), anchor) * anchor - (columns / 2) * step;
        int z = Math.floorDiv(Mth.floor(view.z()), anchor) * anchor - (rows / 2) * step;
        if (pixels == null || pixels.getWidth() != columns || pixels.getHeight() != rows) {
            clear(mc);
            pixels = new NativeImage(columns, rows, false);
            var device = RenderSystem.getDevice();
            texture = device.createTexture(name, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM, columns, rows, 1, 1);
            textureView = device.createTextureView(texture);
        }
        long change = cave ? CaveMap.revision() : ClientMapState.revision();
        if (this.cave != cave || revision != change || x != originX || z != originZ || step != stride || this.alpha != alpha) {
            redraw(pixels, x, z, step, cave, alpha);
            this.alpha = alpha;
            pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture);
            originX = x;
            originZ = z;
            stride = step;
            revision = change;
            this.cave = cave;
        }

        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate((float) view.middleX(), (float) view.middleY());
        pose.rotate((float) Math.toRadians(view.degrees()));
        pose.translate((float) ((x - view.x()) * view.scale()), (float) ((z - view.z()) * view.scale()));
        float size = (float) (step * view.scale());
        pose.scale(size, size);
        graphics.blit(textureView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST),
                0, 0, columns, rows, 0, 1, 0, 1);
        pose.popMatrix();
    }

    private static int roundedSize(int span, double scale, int step) {
        int pixels = (int) Math.ceil(span / (scale * step)) + 36;
        return (pixels + 31) / 32 * 32;
    }

    private static void redraw(NativeImage image, int originX, int originZ, int step, boolean cave, int alpha) {
        for (int row = 0; row < image.getHeight(); row++) {
            int z = originZ + row * step;
            int previousChunk = Integer.MIN_VALUE;
            SharedMapChunk tile = null;
            for (int column = 0; column < image.getWidth(); column++) {
                int x = originX + column * step;
                int chunkX = x >> 4;
                if (chunkX != previousChunk) {
                    tile = cave ? CaveMap.chunk(chunkX, z >> 4) : ClientMapState.chunk(chunkX, z >> 4);
                    previousChunk = chunkX;
                }
                int abgr = tile == null ? EMPTY : SharedMapChunk.swapRedBlue(tile.color(x & 15, z & 15));
                if ((abgr >>> 24) == 0) abgr = EMPTY;
                image.setPixelABGR(column, row, (abgr & 0xFFFFFF) | (alpha << 24));
            }
        }
    }

    void clear(Minecraft mc) {
        if (textureView != null) textureView.close();
        if (texture != null) texture.close();
        if (pixels != null) pixels.close();
        textureView = null;
        texture = null;
        pixels = null;
        revision = -1;
    }
}
