package com.sacdj.reachthrough;

import com.sacdj.reachthrough.modules.AutoJoin;
import com.sacdj.reachthrough.modules.Extras;
import com.sacdj.reachthrough.modules.FallPreventer;
import com.sacdj.reachthrough.modules.LayerGuard;
import com.sacdj.reachthrough.modules.MineArea;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;

public class ReachThroughAddon extends MeteorAddon {
    public static final Category CATEGORY = new Category("Mining Master");
    /** Hidden until .dev (see Locks). */
    public static final Category DEV_CATEGORY = new Category("Mining Master Dev");

    @Override
    public void onInitialize() {
        Modules.get().add(new LayerGuard());
        Modules.get().add(new MineArea());
        Modules.get().add(new com.sacdj.reachthrough.modules.LineGuard());
        Modules.get().add(new AutoJoin());
        Modules.get().add(new Extras());
        Modules.get().add(new FallPreventer());
        Modules.get().add(new com.sacdj.reachthrough.modules.MentionPing());
        Modules.get().add(new com.sacdj.reachthrough.modules.ItemInfo());
        Modules.get().add(new com.sacdj.reachthrough.modules.InventorySnapshot());
        Modules.get().add(new com.sacdj.reachthrough.modules.FreeMouse());
        Modules.get().add(new com.sacdj.reachthrough.modules.BlockHighlight());
        Modules.get().add(new com.sacdj.reachthrough.modules.FancySelect());
        Modules.get().add(new com.sacdj.reachthrough.modules.DiscordRpc());
        Modules.get().add(new com.sacdj.reachthrough.modules.AutoExtract());
        Modules.get().add(new com.sacdj.reachthrough.modules.GrassBoots());
        Modules.get().add(new com.sacdj.reachthrough.modules.ClearSlots());
        Modules.get().add(new com.sacdj.reachthrough.modules.SoundReducer());
        Modules.get().add(new com.sacdj.reachthrough.modules.Snowball());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.KeyConflictsCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.BlockCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.SnapshotCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.MuseumCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.GoalCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.DevCommand());
        meteordevelopment.meteorclient.MeteorClient.EVENT_BUS.subscribe(new ActivationWatchdog());
        com.sacdj.reachthrough.hud.Huds.register();
        com.sacdj.reachthrough.hud.HudFreeMove.install();
        FreecamCollision.install();
        BreakIndicatorsNoEsp.install();
        AutoClickerSpam.install();
        ChatCopy.install();
        GuiColors.install();
        AsteroidDefaults.install();
        ModifiedCategory.install();
        InventoryTweaksLimits.install();
        PublicTweaks.install();
    }

    @Override
    public void onRegisterCategories() {
        Modules.registerCategory(CATEGORY);
        Modules.registerCategory(ModifiedCategory.MODIFIED);
        Modules.registerCategory(DEV_CATEGORY);
    }

    @Override
    public String getPackage() {
        return "com.sacdj.reachthrough";
    }
}
