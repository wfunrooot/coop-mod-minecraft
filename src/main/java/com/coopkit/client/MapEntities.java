package com.coopkit.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.parrot.Parrot;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.animal.rabbit.Rabbit;

import java.util.List;

final class MapEntities {
    private static final int QUERY_RADIUS = 230;
    private static final int MAX_ICONS = 96;
    private static ClientLevel level;
    private static List<Mob> nearby = List.of();
    private static int ticks;

    private MapEntities() {}

    static void tick(Minecraft mc) {
        if (!MapOptions.minimap || !MapOptions.mobs || mc.level == null || mc.player == null) {
            clear();
            return;
        }
        if (level != mc.level || ++ticks >= 5) {
            level = mc.level;
            ticks = 0;
            var bounds = mc.player.getBoundingBox().inflate(QUERY_RADIUS, 64, QUERY_RADIUS);
            nearby = level.getEntitiesOfClass(Mob.class, bounds, mob -> mob.isAlive() && !mob.isInvisibleTo(mc.player));
        }
    }

    static void clear() {
        nearby = List.of();
        level = null;
        ticks = 0;
    }

    static void render(GuiGraphicsExtractor graphics, MapView view, Minecraft mc, float partialTick, boolean icons) {
        if (level != mc.level || mc.player == null || !MapOptions.mobs) return;
        int displayed = 0;
        for (Mob mob : nearby) {
            if (!mob.isAlive() || mob.isInvisibleTo(mc.player)) continue;
            var pos = mob.getPosition(partialTick);
            if (CaveMap.active() && Math.abs(pos.y - mc.player.getY()) > 8) continue;
            int x = view.screenX(pos.x, pos.z);
            int y = view.screenY(pos.x, pos.z);
            if (!view.contains(x, y)) continue;
            Face face = icons ? faceFor(mob) : null;
            var texture = face == null ? null : faceTexture(mc, mob, partialTick);
            if (texture != null) {
                graphics.fill(x - 5, y - 5, x + 5, y + 5, 0xDF10161C);
                drawFace(graphics, texture, mob, face, x, y);
            } else {
                graphics.fill(x - 2, y - 2, x + 3, y + 3, 0xD510161C);
                graphics.fill(x - 1, y - 1, x + 2, y + 2, dotColor(mob));
            }
            if (++displayed == MAX_ICONS) break;
        }
    }

    private static void drawFace(GuiGraphicsExtractor graphics, Identifier texture, Mob mob, Face face, int x, int y) {
        if (mob instanceof Rabbit) {
            int earU = mob.isBaby() ? 19 : 27;
            int earHeight = mob.isBaby() ? 4 : 5;
            blitFacePart(graphics, texture, face, x - 3, y - 4, earU, 1, 2, 4, 2, earHeight);
            blitFacePart(graphics, texture, face, x + 1, y - 4, earU + 6, 1, 2, 4, 2, earHeight);
            blitFacePart(graphics, texture, face, x - 4, y - 1, face.u, face.v, 8, 5, face.width, face.height);
        } else if (mob instanceof Parrot) {
            // The eyes are painted on the sides of the head. Include both sides around the front and beak.
            blitFacePart(graphics, texture, face, x - 1, y - 4, 14, 4, 2, 2, 2, 1);
            blitFacePart(graphics, texture, face, x - 4, y - 2, 2, 4, 2, 6, 2, 3);
            blitFacePart(graphics, texture, face, x + 2, y - 2, 6, 4, 2, 6, 2, 3);
            blitFacePart(graphics, texture, face, x - 2, y - 2, face.u, face.v, 4, 6, face.width, face.height);
            blitFacePart(graphics, texture, face, x - 1, y, 17, 8, 2, 3, 1, 2);
        } else {
            blitFacePart(graphics, texture, face, x - 4, y - 4, face.u, face.v, 8, 8, face.width, face.height);
            if (mob instanceof Pig) {
                if (mob.isBaby()) {
                    blitFacePart(graphics, texture, face, x - 2, y, 7, 28, 4, 3, 3, 2);
                } else {
                    blitFacePart(graphics, texture, face, x - 2, y, 17, 17, 4, 3, 4, 3);
                }
            }
            if (face.overlay) {
                blitFacePart(graphics, texture, face, x - 4, y - 4, face.u + 32, face.v, 8, 8, face.width, face.height);
            }
        }
    }

    private static void blitFacePart(GuiGraphicsExtractor graphics, Identifier texture, Face face,
                                     int x, int y, int u, int v, int width, int height, int regionWidth, int regionHeight) {
        graphics.blit(GuiPipeline.TEXTURED, texture, x, y, u, v, width, height,
                regionWidth, regionHeight, face.textureWidth, face.textureHeight);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Identifier faceTexture(Minecraft mc, Mob mob, float partialTick) {
        var renderer = mc.getEntityRenderDispatcher().getRenderer(mob);
        if (!(renderer instanceof LivingEntityRenderer living)) return null;
        // The state is created by the same renderer that consumes it.
        return living.getTextureLocation((net.minecraft.client.renderer.entity.state.LivingEntityRenderState)
                living.createRenderState(mob, partialTick));
    }

    private static int dotColor(Mob mob) {
        return switch (mob.getType().getCategory()) {
            case MONSTER -> 0xFFFF826B;
            case WATER_CREATURE, WATER_AMBIENT, UNDERGROUND_WATER_CREATURE, AXOLOTLS -> 0xFF6DDAF3;
            default -> 0xFFB7DD7B;
        };
    }

    private record Face(int u, int v, int width, int height, int textureWidth, int textureHeight, boolean overlay) {
        Face(int u, int v, int width, int height, int textureWidth, int textureHeight) {
            this(u, v, width, height, textureWidth, textureHeight, false);
        }
    }

    private static final Face HUMANOID = new Face(8, 8, 8, 8, 64, 64, true);
    private static final Face BABY_ZOMBIE = new Face(9, 9, 6, 6, 64, 64);
    private static final Face HEAD_64_32 = new Face(8, 8, 8, 8, 64, 32);
    private static final Face PIG = new Face(8, 8, 8, 8, 64, 64);
    private static final Face BABY_PIG = new Face(6, 21, 7, 6, 32, 32);
    private static final Face COW = new Face(6, 6, 8, 8, 64, 64);
    private static final Face BABY_COW = new Face(5, 23, 6, 6, 64, 64);
    private static final Face SHEEP = new Face(8, 8, 6, 6, 64, 32);
    private static final Face BABY_SHEEP = new Face(5, 5, 5, 5, 64, 32);
    private static final Face WOLF = new Face(4, 4, 6, 6, 64, 32);
    private static final Face BABY_WOLF = new Face(5, 17, 6, 5, 32, 32);
    private static final Face CAT = new Face(5, 5, 5, 4, 64, 32);
    private static final Face BABY_CAT = new Face(4, 4, 5, 4, 32, 32);
    private static final Face FOX = new Face(7, 11, 8, 6, 48, 32);
    private static final Face BABY_FOX = new Face(5, 5, 6, 5, 32, 32);
    private static final Face CHICKEN = new Face(3, 3, 4, 6, 64, 32);
    private static final Face BABY_CHICKEN = new Face(4, 4, 4, 4, 16, 16);
    private static final Face VILLAGER = new Face(8, 8, 8, 10, 64, 64);
    private static final Face BABY_VILLAGER = new Face(7, 7, 8, 8, 64, 64);
    private static final Face SPIDER = new Face(38, 6, 8, 8, 64, 32);
    private static final Face SLIME = new Face(22, 18, 6, 6, 64, 32);
    private static final Face GHAST = new Face(16, 16, 16, 16, 64, 32);
    private static final Face BLAZE = new Face(8, 8, 8, 8, 64, 32);
    private static final Face SNOW_GOLEM = new Face(6, 6, 8, 8, 64, 64);
    private static final Face SQUID = new Face(12, 12, 12, 16, 64, 32);
    private static final Face BABY_SQUID = new Face(8, 8, 8, 10, 32, 32);
    private static final Face COD = new Face(14, 3, 2, 4, 32, 32);
    private static final Face SALMON = new Face(25, 3, 2, 4, 32, 32);
    private static final Face DOLPHIN = new Face(6, 6, 8, 7, 64, 64);
    private static final Face BABY_DOLPHIN = new Face(4, 4, 6, 5, 64, 64);
    private static final Face AXOLOTL = new Face(5, 6, 8, 5, 64, 64);
    private static final Face BABY_AXOLOTL = new Face(4, 12, 6, 3, 32, 32);
    private static final Face BEE = new Face(10, 10, 7, 7, 64, 64);
    private static final Face BABY_BEE = new Face(5, 5, 4, 4, 32, 32);
    private static final Face RABBIT = new Face(5, 21, 5, 5, 64, 64);
    private static final Face BABY_RABBIT = new Face(4, 4, 5, 4, 32, 32);
    private static final Face PARROT = new Face(4, 4, 2, 3, 32, 32);

    private static Face faceFor(Mob mob) {
        var type = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        if (!type.getNamespace().equals("minecraft")) return null;
        boolean baby = mob.isBaby();
        return switch (type.getPath()) {
            case "zombie", "husk", "drowned", "giant" -> baby ? BABY_ZOMBIE : HUMANOID;
            case "creeper", "skeleton", "stray", "wither_skeleton", "enderman" -> HEAD_64_32;
            case "pig" -> baby ? BABY_PIG : PIG;
            case "cow", "mooshroom" -> baby ? BABY_COW : COW;
            case "sheep" -> baby ? BABY_SHEEP : SHEEP;
            case "chicken" -> baby ? BABY_CHICKEN : CHICKEN;
            case "wolf" -> baby ? BABY_WOLF : WOLF;
            case "cat", "ocelot" -> baby ? BABY_CAT : CAT;
            case "fox" -> baby ? BABY_FOX : FOX;
            case "villager" -> baby ? BABY_VILLAGER : VILLAGER;
            case "wandering_trader", "pillager", "evoker", "vindicator",
                    "illusioner", "witch", "zombie_villager" -> VILLAGER;
            case "spider", "cave_spider" -> SPIDER;
            case "slime" -> SLIME;
            case "ghast" -> GHAST;
            case "blaze" -> BLAZE;
            case "snow_golem" -> SNOW_GOLEM;
            case "squid", "glow_squid" -> baby ? BABY_SQUID : SQUID;
            case "cod" -> COD;
            case "salmon" -> SALMON;
            case "dolphin" -> baby ? BABY_DOLPHIN : DOLPHIN;
            case "axolotl" -> baby ? BABY_AXOLOTL : AXOLOTL;
            case "bee" -> baby ? BABY_BEE : BEE;
            case "rabbit" -> baby ? BABY_RABBIT : RABBIT;
            case "parrot" -> PARROT;
            default -> null;
        };
    }
}
