package dev.gga.techextensions.items.tool.industrial;

import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;
import dev.gga.techextensions.component.TEDataComponentTypes;
import dev.gga.techextensions.config.TechExtensionsConfig;
import dev.gga.techextensions.init.TEContent;
import dev.gga.techextensions.init.TEItemSettings;
import dev.gga.techextensions.init.TEToolMaterials;
import dev.gga.techextensions.items.TEEnergyItem;
import dev.gga.techextensions.utils.TECuttingUtils;
import dev.gga.techextensions.utils.TEItemsUtils;
import dev.gga.techextensions.utils.TEMiningUtils;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Shearable;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.enchantment.EnchantmentCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.PumpkinBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import reborncore.api.IToolHandler;
import reborncore.common.powerSystem.RcEnergyTier;
import reborncore.common.util.ItemUtils;
import techreborn.utils.ToolsUtil;

public class MetaToolItem extends Item implements TEEnergyItem, IToolHandler {
    public enum MetaToolMode {
        INACTIVE,
        AOE_3x3,
        SMART, // Vein-mining for ores, tree-capitating for logs/leaves, 3x3 otherwise
    }

    private final Multimap<Attribute, AttributeModifier> attributeModifiers;

    public MetaToolItem(String name) {
        // Not a TieredItem: its getTier() clashes with RcEnergyItem's in Mojang mappings
        super(TEItemSettings.unbreakable(name).durability(TEToolMaterials.META_TOOL.getUses()));
        // Same modifiers as a DiggerItem with 3 attack damage and 1 attack speed
        attributeModifiers = ImmutableMultimap.of(
                Attributes.ATTACK_DAMAGE,
                new AttributeModifier(
                        BASE_ATTACK_DAMAGE_UUID,
                        "Tool modifier",
                        3f + TEToolMaterials.META_TOOL.getAttackDamageBonus(),
                        AttributeModifier.Operation.ADDITION),
                Attributes.ATTACK_SPEED,
                new AttributeModifier(
                        BASE_ATTACK_SPEED_UUID, "Tool modifier", 1f, AttributeModifier.Operation.ADDITION));
    }

    @Override
    public Multimap<Attribute, AttributeModifier> getDefaultAttributeModifiers(EquipmentSlot slot) {
        return slot == EquipmentSlot.MAINHAND ? attributeModifiers : super.getDefaultAttributeModifiers(slot);
    }

    /**
     * Whether `category` holds enchantments the Meta Tool takes besides the durability ones: mining and weapon ones.
     * It is neither a `DiggerItem` nor a `SwordItem`, and 1.20.1 has no enchantable item tags, so mixins ask this.
     */
    public static boolean canEnchant(Item item, EnchantmentCategory category) {
        return item instanceof MetaToolItem
                && (category == EnchantmentCategory.DIGGER || category == EnchantmentCategory.WEAPON);
    }

    // No tool component before 1.20.5: it mines and drops its blocks like a Netherite tool would
    @Override
    public boolean isCorrectToolForDrops(BlockState state) {
        return state.is(TEContent.BlockTags.META_TOOL_MINEABLE);
    }

    private MetaToolMode getCurrentMode(ItemStack stack) {
        if (!ItemUtils.isActive(stack) || TEDataComponentTypes.getToolMode(stack) == null) {
            return MetaToolMode.INACTIVE;
        }
        int currentModeOrdinal = TEDataComponentTypes.getToolMode(stack);
        return MetaToolMode.values()[currentModeOrdinal];
    }

    private void switchMode(ItemStack stack, int cost, Player entity) {
        ItemUtils.checkActive(stack, cost, entity);
        if (!ItemUtils.isActive(stack)) {
            ItemUtils.switchActive(stack, cost, entity);
            TEDataComponentTypes.setToolMode(stack, MetaToolMode.AOE_3x3.ordinal());
            if (entity instanceof ServerPlayer serverPlayerEntity) {
                serverPlayerEntity.displayClientMessage(
                        Component.translatable("techextensions.message.set_to")
                                .withStyle(ChatFormatting.GRAY)
                                .append(" ")
                                .append(Component.translatable("techextensions.message.meta_tool.mode_aoe_3x3")
                                        .withStyle(ChatFormatting.GOLD)),
                        true);
            }
        } else {
            // Cycle through modes
            MetaToolMode[] metaToolModes = MetaToolMode.values();
            int currentModeOrdinal = getCurrentMode(stack).ordinal();
            int nextMode = (currentModeOrdinal + 1) % metaToolModes.length;
            TEDataComponentTypes.setToolMode(stack, nextMode);
            // If we cycled back to INACTIVE, turn off the tool
            if (nextMode == MetaToolMode.INACTIVE.ordinal()) {
                ItemUtils.switchActive(stack, cost, entity);
            }
            if (entity instanceof ServerPlayer serverPlayerEntity) {
                String modeTranslationKey = switch (metaToolModes[nextMode]) {
                    case INACTIVE -> "techextensions.message.meta_tool.mode_inactive";
                    case AOE_3x3 -> "techextensions.message.meta_tool.mode_aoe_3x3";
                    case SMART -> "techextensions.message.meta_tool.mode_smart";
                };
                serverPlayerEntity.displayClientMessage(
                        Component.translatable("techextensions.message.set_to")
                                .withStyle(ChatFormatting.GRAY)
                                .append(" ")
                                .append(Component.translatable(modeTranslationKey)
                                        .withStyle(ChatFormatting.GOLD)),
                        true);
            }
        }
    }

    // MiningToolItem
    @Override
    public float getDestroySpeed(ItemStack stack, BlockState state) {
        if (getStoredEnergy(stack) >= TechExtensionsConfig.metaToolCost) {
            return TEToolMaterials.META_TOOL.getSpeed();
        }
        return 1.0F;
    }

    @Override
    public boolean mineBlock(
            ItemStack stack, Level worldIn, BlockState blockIn, BlockPos pos, LivingEntity entityLiving) {
        int cost = TechExtensionsConfig.metaToolCost;
        if (!(entityLiving instanceof Player)) {
            tryUseEnergy(stack, cost);
            return true;
        }

        switch (getCurrentMode(stack)) {
            case INACTIVE -> tryUseEnergy(stack, cost);
            case AOE_3x3 -> TEMiningUtils.mineAoe3x3(stack, worldIn, pos, entityLiving);
            case SMART -> {
                // blockIn is the state of the block being mined, so it tells us which smart behaviour applies
                if (TEMiningUtils.isValidVeinMineStartBlock(blockIn)) {
                    breakAll(stack, worldIn, entityLiving, TEMiningUtils.findVein(worldIn, pos), cost);
                } else if (TECuttingUtils.isValidTreeCapitateStartBlock(blockIn)) {
                    TECuttingUtils.FindWoodResult tree = TECuttingUtils.findWood(worldIn, pos);
                    breakAll(stack, worldIn, entityLiving, tree.wood(), cost);
                    // Leaves are free to break
                    breakAll(stack, worldIn, entityLiving, tree.leaves(), 0);
                } else {
                    TEMiningUtils.mineAoe3x3(stack, worldIn, pos, entityLiving);
                }
            }
        }

        return true;
    }

    /** Breaks every position with the tool. {@code ToolsUtil.breakBlock} charges the energy and skips when out. */
    private static void breakAll(
            ItemStack stack, Level world, LivingEntity miner, List<BlockPos> positions, int costPerBlock) {
        for (BlockPos target : positions) {
            ToolsUtil.breakBlock(stack, world, target, miner, costPerBlock);
        }
    }

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        if (tryUseEnergy(stack, TechExtensionsConfig.metaToolHitCost)
                && target.level() instanceof ServerLevel serverWorld) {
            // Mobs can wield the tool too (picked up, or handed over by the Vacuum Gun)
            DamageSource source = attacker instanceof Player player
                    ? serverWorld.damageSources().playerAttack(player)
                    : serverWorld.damageSources().mobAttack(attacker);
            target.hurt(source, 8F);
        }
        return true;
    }

    // Item
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand interactionHand) {
        final ItemStack stack = player.getItemInHand(interactionHand);
        if (player.isShiftKeyDown()) {
            switchMode(stack, TechExtensionsConfig.metaToolCost, player);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }
        return InteractionResultHolder.pass(stack);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || player.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }
        InteractionResult tryUse = Items.NETHERITE_AXE.useOn(context);
        if (tryUse != InteractionResult.PASS) {
            return tryUse;
        }

        tryUse = Items.SHEARS.useOn(context);
        if (tryUse != InteractionResult.PASS) {
            return tryUse;
        }

        tryUse = shearBlock(context);
        if (tryUse != InteractionResult.PASS) {
            return tryUse;
        }

        tryUse = Items.NETHERITE_SHOVEL.useOn(context);
        if (tryUse != InteractionResult.PASS) {
            return tryUse;
        }

        return TEItemsUtils.placeTorch(context);
    }

    /**
     * Carves a pumpkin or harvests a full hive.
     * Those blocks test for `Items.SHEARS` itself, so the block's own interaction runs with a stand-in pair of shears.
     */
    private InteractionResult shearBlock(UseOnContext context) {
        Level level = context.getLevel();
        ItemStack stack = context.getItemInHand();
        BlockState state = level.getBlockState(context.getClickedPos());
        boolean shearable = state.getBlock() instanceof PumpkinBlock
                || (state.getBlock() instanceof BeehiveBlock
                        && state.getValue(BeehiveBlock.HONEY_LEVEL) >= BeehiveBlock.MAX_HONEY_LEVELS);
        int cost = TechExtensionsConfig.metaToolCost;
        if (!shearable || getStoredEnergy(stack) < cost) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        BlockHitResult hit = new BlockHitResult(
                context.getClickLocation(), context.getClickedFace(), context.getClickedPos(), context.isInside());
        // Blocks read the held item from the player here, so the shears go in the hand for the call
        Player player = context.getPlayer();
        InteractionHand hand = context.getHand();
        player.setItemInHand(hand, new ItemStack(Items.SHEARS));
        InteractionResult result = state.use(level, player, hand, hit);
        player.setItemInHand(hand, stack);
        if (result.consumesAction()) {
            tryUseEnergy(stack, cost);
        }
        return result;
    }

    /**
     * Shears sheep, mooshrooms, snow golems and the like.
     * Those entities test for `Items.SHEARS` itself, so the tool shears them directly through `Shearable`.
     */
    @Override
    public InteractionResult interactLivingEntity(
            ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        int cost = TechExtensionsConfig.metaToolCost;
        if (!(target instanceof Shearable shearable)
                || !shearable.readyForShearing()
                || getStoredEnergy(stack) < cost) {
            return InteractionResult.PASS;
        }
        if (!target.level().isClientSide()) {
            shearable.shear(SoundSource.PLAYERS);
            target.gameEvent(GameEvent.SHEAR, player);
            tryUseEnergy(stack, cost);
        }
        return InteractionResult.sidedSuccess(target.level().isClientSide());
    }

    @Override
    public int getEnchantmentValue() {
        return TEToolMaterials.META_TOOL.getEnchantmentValue();
    }

    @Override
    public boolean isValidRepairItem(ItemStack stack, ItemStack repairCandidate) {
        return TEToolMaterials.META_TOOL.getRepairIngredient().test(repairCandidate);
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return ItemUtils.getPowerForDurabilityBar(stack);
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return ItemUtils.getColorForDurabilityBar(stack);
    }

    // RcEnergyItem
    @Override
    public long getEnergyCapacity(ItemStack stack) {
        return TechExtensionsConfig.metaToolCharge;
    }

    @Override
    public long getEnergyMaxOutput(ItemStack stack) {
        return 0;
    }

    @Override
    public RcEnergyTier getTier() {
        return RcEnergyTier.INSANE;
    }

    // IToolHandler
    @Override
    public boolean handleTool(
            ItemStack stack, BlockPos pos, Level world, Player player, Direction side, boolean damage) {
        if (!player.level().isClientSide() && this.getStoredEnergy(stack) >= 5.0) {
            this.tryUseEnergy(stack, 5);
            return true;
        } else {
            return false;
        }
    }
}
