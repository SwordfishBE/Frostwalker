package net.frostwalker;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FrostedIceBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.PowderSnowBlock;

public class FrostwalkerGameTests {
    private static final BlockPos WATER = new BlockPos(2, 1, 2);

    @GameTest
    public void commandsAllowRegularPlayerAndRejectConsole(GameTestHelper h) {
        var server = h.getLevel().getServer();
        // Joining the test server also builds and sends the command tree for this player.
        var player = h.makeMockServerPlayerInLevel();
        try {
            var commands = server.getCommands();
            var playerSource = player.createCommandSourceStack().withPermission(PermissionSet.NO_PERMISSIONS);
            commands.performPrefixedCommand(playerSource, "frostwalker off");
            h.assertFalse(Frostwalker.isEnabled(player), "Non-operator player must be able to turn Frost Walker off");
            commands.performPrefixedCommand(playerSource, "frostwalker on");
            h.assertTrue(Frostwalker.isEnabled(player), "Non-operator player must be able to turn Frost Walker on");
            commands.performPrefixedCommand(playerSource, "frostwalker toggle");
            h.assertFalse(Frostwalker.isEnabled(player), "Non-operator player must be able to toggle Frost Walker");
            commands.performPrefixedCommand(playerSource, "frostwalker");
            h.assertTrue(Frostwalker.isEnabled(player), "The root command must also toggle Frost Walker");

            var messages = new ArrayList<Component>();
            var console = server.createCommandSourceStack().withSource(new CommandSource() {
                @Override public void sendSystemMessage(Component message) { messages.add(message); }
                @Override public boolean acceptsSuccess() { return true; }
                @Override public boolean acceptsFailure() { return true; }
                @Override public boolean shouldInformAdmins() { return false; }
            });
            commands.performPrefixedCommand(console, "frostwalker off");
            var expectedError = CommandSourceStack.ERROR_NOT_PLAYER.create().getRawMessage().getString();
            h.assertTrue(messages.stream().anyMatch(message -> message.getString().contains(expectedError)),
                    "The server console must receive the player-only error");
            h.assertTrue(Frostwalker.isEnabled(player), "A rejected console command must not modify player state");
        } finally {
            server.getPlayerList().remove(player);
        }
        h.succeed();
    }

    @GameTest
    public void loadsOnClientAndDedicatedServer(GameTestHelper h) {
        var metadata = net.fabricmc.loader.api.FabricLoader.getInstance()
                .getModContainer("frostwalker").orElseThrow().getMetadata();
        h.assertTrue(metadata.getEnvironment().matches(net.fabricmc.api.EnvType.CLIENT),
                "Must load on the client so singleplayer can initialize the mod");
        h.assertTrue(metadata.getEnvironment().matches(net.fabricmc.api.EnvType.SERVER),
                "Must continue to load on dedicated servers");
        h.succeed();
    }

    @GameTest
    public void minecraftVersionRangeUsesLoaderNormalization(GameTestHelper h) throws Exception {
        var dependency = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("frostwalker")
                .orElseThrow().getMetadata().getDepends().stream()
                .filter(dep -> dep.getModId().equals("minecraft")).findFirst().orElseThrow();
        for (String id : List.of("26.4-snapshot-6", "26.4-snapshot-7", "26.4-snapshot-8", "26.4-snapshot-10",
                "26.4-pre-1", "26.4-pre-2", "26.4-rc-1", "26.4", "26.4.1-rc-1", "26.4.1")) {
            h.assertTrue(dependency.matches(normalizedVersion(id)), "Must accept " + id);
        }
        for (String id : List.of("26.3", "26.4-snapshot-1", "26.4-snapshot-5",
                "26.4.2-pre-1", "26.4.2", "26.5-snapshot-1", "26.5", "27.1")) {
            h.assertFalse(dependency.matches(normalizedVersion(id)), "Must reject " + id);
        }
        h.succeed();
    }

    private net.fabricmc.loader.api.Version normalizedVersion(String id) throws Exception {
        return net.fabricmc.loader.api.Version.parse(
                net.fabricmc.loader.impl.game.minecraft.McVersionLookup.normalizeVersion(id,
                        net.fabricmc.loader.impl.game.minecraft.McVersionLookup.getRelease(id)));
    }

    private ItemStack boots(GameTestHelper h, int level) {
        var stack = new ItemStack(Items.DIAMOND_BOOTS);
        stack.enchant(h.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.FROST_WALKER), level);
        return stack;
    }

    private LivingEntity wearer(GameTestHelper h, int level) {
        var zombie = h.spawn(EntityTypes.ZOMBIE, WATER.above());
        zombie.setNoAi(true);
        zombie.setItemSlot(EquipmentSlot.FEET, boots(h, level));
        var pos = h.absolutePos(WATER.above());
        zombie.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        zombie.setOnGround(true);
        return zombie;
    }

    private void water(GameTestHelper h) {
        h.setBlock(WATER, Blocks.WATER);
        h.setBlock(WATER.above(), Blocks.AIR);
    }

    @GameTest
    public void stationaryIceBothLevels(GameTestHelper h) {
        for (int level = 1; level <= 2; level++) {
            water(h);
            var wearer = wearer(h, level);
            FrostWalkerEffect.tick(wearer);
            h.assertBlockPresent(Blocks.FROSTED_ICE, WATER);
            wearer.discard();
        }
        h.succeed();
    }

    @GameTest
    public void livingTickHookGeneratesIce(GameTestHelper h) {
        water(h);
        var wearer = wearer(h, 1);
        wearer.tick();
        h.assertBlockPresent(Blocks.FROSTED_ICE, WATER);
        h.succeed();
    }

    @GameTest
    public void allTenMountsUseRiderBoots(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        player.setItemSlot(EquipmentSlot.FEET, boots(h, 1));
        for (var type : List.of(EntityTypes.HORSE, EntityTypes.CAMEL, EntityTypes.PIG,
                EntityTypes.DONKEY, EntityTypes.MULE, EntityTypes.SKELETON_HORSE,
                EntityTypes.ZOMBIE_HORSE, EntityTypes.CAMEL_HUSK,
                EntityTypes.LLAMA, EntityTypes.TRADER_LLAMA)) {
            water(h);
            var mount = h.spawn(type, WATER.above());
            mount.setNoAi(true);
            var pos = h.absolutePos(WATER.above());
            mount.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            mount.setOnGround(true);
            h.assertTrue(player.startRiding(mount, true, true), "Rider must mount " + type);
            FrostWalkerEffect.tick(player);
            h.assertBlockPresent(Blocks.FROSTED_ICE, WATER);
            player.stopRiding();
            mount.discard();
        }
        h.succeed();
    }

    @GameTest
    public void stridersBoatsAndOtherVehiclesExcluded(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        player.setItemSlot(EquipmentSlot.FEET, boots(h, 2));
        for (var type : List.of(EntityTypes.STRIDER, EntityTypes.OAK_BOAT, EntityTypes.MINECART,
                EntityTypes.HAPPY_GHAST, EntityTypes.NAUTILUS)) {
            water(h);
            var mount = h.spawn(type, WATER.above());
            mount.setOnGround(true);
            h.assertTrue(player.startRiding(mount, true, true), "Rider must mount " + type);
            FrostWalkerEffect.tick(player);
            h.assertBlockPresent(Blocks.WATER, WATER);
            player.stopRiding();
            mount.discard();
        }
        h.succeed();
    }

    @GameTest
    public void toggleStopsCustomAndVanillaIce(GameTestHelper h) {
        water(h);
        var wearer = wearer(h, 2);
        Frostwalker.setEnabled(wearer, false);
        FrostWalkerEffect.tick(wearer);
        EnchantmentHelper.runLocationChangedEffects(h.getLevel(), wearer);
        h.assertBlockPresent(Blocks.WATER, WATER);
        Frostwalker.setEnabled(wearer, true);
        EnchantmentHelper.runLocationChangedEffects(h.getLevel(), wearer);
        h.assertBlockPresent(Blocks.FROSTED_ICE, WATER);
        h.succeed();
    }

    @GameTest
    public void powderSnowKeepsVanillaBehavior(GameTestHelper h) {
        var wearer = wearer(h, 1);
        h.assertFalse(PowderSnowBlock.canEntityWalkOnPowderSnow(wearer), "Frost Walker must not add snow support");
        Frostwalker.setEnabled(wearer, false);
        h.assertFalse(PowderSnowBlock.canEntityWalkOnPowderSnow(wearer), "Toggle leaves vanilla snow behavior unchanged");
        wearer.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));
        h.assertTrue(PowderSnowBlock.canEntityWalkOnPowderSnow(wearer), "Vanilla leather still supports snow");
        h.succeed();
    }

    @GameTest
    public void airborneAndUnequippedDoNotFreeze(GameTestHelper h) {
        water(h);
        var wearer = wearer(h, 1);
        wearer.setOnGround(false);
        FrostWalkerEffect.tick(wearer);
        h.assertBlockPresent(Blocks.WATER, WATER);
        wearer.setOnGround(true);
        wearer.setItemSlot(EquipmentSlot.MAINHAND, boots(h, 1));
        wearer.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
        FrostWalkerEffect.tick(wearer);
        h.assertBlockPresent(Blocks.WATER, WATER);
        h.assertFalse(PowderSnowBlock.canEntityWalkOnPowderSnow(wearer), "Held boots do not support snow");
        h.succeed();
    }

    @GameTest
    public void flowingWaterLavaAndCoveredWaterUntouched(GameTestHelper h) {
        var wearer = wearer(h, 1);
        h.setBlock(WATER, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 1));
        FrostWalkerEffect.tick(wearer);
        h.assertBlockProperty(WATER, LiquidBlock.LEVEL, 1);
        h.setBlock(WATER, Blocks.LAVA);
        FrostWalkerEffect.tick(wearer);
        h.assertBlockPresent(Blocks.LAVA, WATER);
        water(h);
        h.setBlock(WATER.above(), Blocks.STONE);
        FrostWalkerEffect.tick(wearer);
        h.assertBlockPresent(Blocks.WATER, WATER);
        h.succeed();
    }

    @GameTest
    public void enchantmentLevelControlsRadius(GameTestHelper h) {
        var edge = WATER.offset(3, 0, 0);
        water(h);
        h.setBlock(edge, Blocks.WATER);
        var wearer = wearer(h, 1);
        FrostWalkerEffect.tick(wearer);
        h.assertBlockPresent(Blocks.WATER, edge);
        wearer.setItemSlot(EquipmentSlot.FEET, boots(h, 2));
        FrostWalkerEffect.tick(wearer);
        h.assertBlockPresent(Blocks.FROSTED_ICE, edge);
        h.succeed();
    }

    @GameTest
    public void mountedToggleAndBootRemoval(GameTestHelper h) {
        water(h);
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        var mount = h.spawn(EntityTypes.HORSE, WATER.above());
        mount.setNoAi(true);
        mount.setOnGround(true);
        h.assertTrue(player.startRiding(mount, true, true), "Rider must mount");
        player.setItemSlot(EquipmentSlot.FEET, boots(h, 2));
        Frostwalker.setEnabled(player, false);
        FrostWalkerEffect.tick(player);
        h.assertBlockPresent(Blocks.WATER, WATER);
        Frostwalker.setEnabled(player, true);
        player.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
        FrostWalkerEffect.tick(player);
        h.assertBlockPresent(Blocks.WATER, WATER);
        h.succeed();
    }

    @GameTest
    public void stationaryIceRefreshesAndSchedulesMelting(GameTestHelper h) {
        water(h);
        var wearer = wearer(h, 1);
        FrostWalkerEffect.tick(wearer);
        h.assertTrue(h.getLevel().getBlockTicks().hasScheduledTick(h.absolutePos(WATER), Blocks.FROSTED_ICE),
                "Ice retains vanilla scheduled melting");
        h.setBlock(WATER, Blocks.FROSTED_ICE.defaultBlockState().setValue(FrostedIceBlock.AGE, 2));
        FrostWalkerEffect.tick(wearer);
        h.assertBlockProperty(WATER, FrostedIceBlock.AGE, 0);
        h.succeed();
    }
}
