package com.coopkit.pranks;

import com.coopkit.CoopKit;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.Registry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.rabbit.Rabbit;
import net.minecraft.world.entity.animal.equine.AbstractChestedHorse;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.util.Map;
import static java.util.Map.entry;

public final class AnimalSnacks {
    private static final String PET_NAME = "CoopKitPetName";
    private static final String ANIMAL_DATA = "CoopKitAnimal";
    private static final String DATA_VERSION = "CoopKitAnimalVersion";
    private AnimalSnacks() {}

    public static void register() {
        Map<EntityType<?>, Item> snacks = Map.ofEntries(
                snack(EntityTypes.CHICKEN, "held_chicken", 2),
                snack(EntityTypes.PIG, "held_pig", 3),
                snack(EntityTypes.COW, "held_cow", 4),
                snack(EntityTypes.SHEEP, "held_sheep", 4),
                snack(EntityTypes.MOOSHROOM, "held_mooshroom", 4),
                snack(EntityTypes.RABBIT, "held_rabbit", 2),
                snack(EntityTypes.BAT, "held_bat", 1),
                snack(EntityTypes.CAT, "held_cat", 2),
                snack(EntityTypes.PARROT, "held_parrot", 2),
                snack(EntityTypes.HORSE, "held_horse", 4),
                snack(EntityTypes.DONKEY, "held_donkey", 4),
                snack(EntityTypes.MULE, "held_mule", 4),
                snack(EntityTypes.CAMEL, "held_camel", 4),
                snack(EntityTypes.BEE, "held_bee", 1),
                snack(EntityTypes.GOAT, "held_goat", 3),
                snack(EntityTypes.WOLF, "held_wolf", 3),
                snack(EntityTypes.LLAMA, "held_llama", 4),
                snack(EntityTypes.TRADER_LLAMA, "held_trader_llama", 4));

        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            Item snack = snacks.get(entity.getType());
            if (snack == null || hand != InteractionHand.MAIN_HAND || player.isSpectator()
                    || !player.isShiftKeyDown() || !player.getMainHandItem().isEmpty()
                    || !canPickUp(entity)) {
                return InteractionResult.PASS;
            }
            if (!level.isClientSide()) {
                ItemStack stack = new ItemStack(snack);
                var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
                entity.saveWithoutId(output);
                CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
                    tag.put(ANIMAL_DATA, output.buildResult());
                    tag.putInt(DATA_VERSION, net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version());
                    if (isPet(entity)) tag.putString(PET_NAME, entity.getName().getString());
                });
                if (entity.hasCustomName()) stack.set(DataComponents.CUSTOM_NAME, entity.getName());
                player.setItemInHand(hand, stack);
                entity.discard();
            }
            return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
        });
    }

    private static boolean canPickUp(Entity entity) {
        if (!entity.isAlive() || entity.isVehicle() || entity.isPassenger()) return false;
        if (entity instanceof Leashable mob && mob.isLeashed()) return false;
        if (entity instanceof Rabbit rabbit && rabbit.getVariant() == Rabbit.Variant.EVIL) return false;
        if (entity instanceof AbstractHorse horse && !horse.getItemBySlot(EquipmentSlot.SADDLE).isEmpty()) return false;
        if (entity instanceof AbstractChestedHorse horse && horse.hasChest()) return false;
        return !(entity instanceof Horse horse && !horse.getItemBySlot(EquipmentSlot.BODY).isEmpty());
    }

    private static boolean isPet(Entity entity) {
        return (entity instanceof TamableAnimal animal && animal.isTame())
                || (entity instanceof AbstractHorse horse && horse.isTamed());
    }

    private static Map.Entry<EntityType<?>, Item> snack(EntityType<?> type, String name, int nutrition) {
        FoodProperties food = new FoodProperties.Builder().nutrition(nutrition)
                .saturationModifier(0.3F).alwaysEdible().build();
        var id = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(CoopKit.MODID, name));
        Item item = Registry.register(BuiltInRegistries.ITEM, id,
                new SnackItem(type, new Item.Properties().setId(id).stacksTo(1).food(food)));
        return entry(type, item);
    }

    private static final class SnackItem extends Item {
        private final EntityType<?> type;

        private SnackItem(EntityType<?> type, Properties properties) {
            super(properties);
            this.type = type;
        }

        @Override
        public InteractionResult use(Level level, Player player, InteractionHand hand) {
            if (player.isShiftKeyDown()) return InteractionResult.PASS;
            return super.use(level, player, hand);
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            var player = context.getPlayer();
            if (player == null || !player.isShiftKeyDown()) return InteractionResult.PASS;
            var stack = context.getItemInHand();
            CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            if (tag.getCompound(ANIMAL_DATA).isEmpty()) {
                if (player instanceof ServerPlayer serverPlayer) {
                    serverPlayer.sendOverlayMessage(Component.translatable("coopkit.animal.legacy"));
                }
                return InteractionResult.FAIL;
            }
            if (!(context.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;

            var pos = context.getClickedPos().relative(context.getClickedFace());
            if (!level.mayInteract(player, pos) || !player.mayUseItemAt(pos, context.getClickedFace(), stack)
                    || level.isOutsideBuildHeight(pos)) return InteractionResult.FAIL;

            Entity animal = type.create(level, EntitySpawnReason.LOAD);
            if (animal == null) return InteractionResult.FAIL;
            CompoundTag animalData = tag.getCompoundOrEmpty(ANIMAL_DATA).copy();
            int version = tag.getIntOr(DATA_VERSION, 3465);
            int current = net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version();
            if (version < current) {
                animalData.putString("id", BuiltInRegistries.ENTITY_TYPE.getKey(type).toString());
                var entities = new net.minecraft.nbt.ListTag();
                entities.add(animalData);
                CompoundTag wrapper = new CompoundTag();
                wrapper.put("Entities", entities);
                animalData = net.minecraft.util.datafix.DataFixTypes.ENTITY_CHUNK
                        .update(level.getServer().getFixerUpper(), wrapper, version, current)
                        .getListOrEmpty("Entities").getCompoundOrEmpty(0);
            }
            animal.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), animalData));
            animal.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, animal.getYRot(), animal.getXRot());
            animal.setDeltaMovement(0, 0, 0);
            animal.fallDistance = 0;
            for (ServerLevel world : level.getServer().getAllLevels()) {
                if (world.getEntity(animal.getUUID()) != null) return InteractionResult.FAIL;
            }
            if (!level.getWorldBorder().isWithinBounds(animal.getBoundingBox()) || !level.noCollision(animal)
                    || !level.getEntities(animal, animal.getBoundingBox(), Entity::isPickable).isEmpty()
                    || !level.addFreshEntity(animal)) {
                if (player instanceof ServerPlayer serverPlayer) {
                    serverPlayer.sendOverlayMessage(Component.translatable("coopkit.animal.no_space"));
                }
                return InteractionResult.FAIL;
            }
            if (player.getAbilities().instabuild) {
                player.setItemInHand(context.getHand(), ItemStack.EMPTY);
            } else {
                stack.shrink(1);
            }
            return InteractionResult.CONSUME;
        }

        @Override
        public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity eater) {
            var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            String pet = tag.getStringOr(PET_NAME, "");
            ItemStack remaining = super.finishUsingItem(stack, level, eater);
            if (!pet.isEmpty() && eater instanceof ServerPlayer player && player.level().getServer() != null) {
                int variant = 1 + player.getRandom().nextInt(3);
                player.level().getServer().getPlayerList().broadcastSystemMessage(Component.translatable(
                        "coopkit.msg.pet_eaten." + variant, pet, player.getDisplayName()), false);
            }
            return remaining;
        }
    }
}
