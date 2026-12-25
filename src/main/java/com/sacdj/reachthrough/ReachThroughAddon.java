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
        StarterConfig.install();
        Modules.get().add(new LayerGuard());
        Modules.get().add(new MineArea());
        Modules.get().add(new com.sacdj.reachthrough.modules.LineGuard());
        Modules.get().add(new com.sacdj.reachthrough.modules.BlockGuard());
        Modules.get().add(new com.sacdj.reachthrough.modules.BreakGuard());
        Modules.get().add(new com.sacdj.reachthrough.modules.GuiMove());
        Modules.get().add(new com.sacdj.reachthrough.modules.EntitySelection());
        Modules.get().add(new AutoJoin());
        Modules.get().add(new com.sacdj.reachthrough.modules.GuiHelpers());
        Modules.get().add(new Extras());
        Modules.get().add(new FallPreventer());
        Modules.get().add(new com.sacdj.reachthrough.modules.MentionPing());
        Modules.get().add(new com.sacdj.reachthrough.modules.ItemInfo());
        Modules.get().add(new com.sacdj.reachthrough.modules.InventorySnapshot());
        Modules.get().add(new com.sacdj.reachthrough.modules.FreeMouse());
        Modules.get().add(new com.sacdj.reachthrough.modules.HoverShot());
        Modules.get().add(new com.sacdj.reachthrough.modules.HornPlayer());
        Modules.get().add(new com.sacdj.reachthrough.modules.HornCalibrator());
        Modules.get().add(new com.sacdj.reachthrough.modules.BlockHighlight());
        Modules.get().add(new com.sacdj.reachthrough.modules.FancySelect());
        Modules.get().add(new com.sacdj.reachthrough.modules.DiscordRpc());
        Modules.get().add(new com.sacdj.reachthrough.modules.AutoExtract());
        Modules.get().add(new com.sacdj.reachthrough.modules.GrassBoots());
        Modules.get().add(new com.sacdj.reachthrough.modules.ClearSlots());
        Modules.get().add(new com.sacdj.reachthrough.modules.SoundReducer());
        Modules.get().add(new com.sacdj.reachthrough.modules.Snowball());
        Modules.get().add(new com.sacdj.reachthrough.modules.SnowBoots());
        Modules.get().add(new com.sacdj.reachthrough.modules.SnowShovel());
        Modules.get().add(new com.sacdj.reachthrough.modules.DirtShovel());
        Modules.get().add(new com.sacdj.reachthrough.modules.Alerts());
        Modules.get().add(new com.sacdj.reachthrough.modules.OnJoinDf());
        Modules.get().add(new com.sacdj.reachthrough.modules.SoundListener());
        Modules.get().add(new com.sacdj.reachthrough.modules.ItemGlow());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.KeyConflictsCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.BlockCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.GuardCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.SnapshotCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.HornCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.MuseumCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.ItemsCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.GoalCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.NoteCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.RareIgnoreCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.RecipeCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.CalcCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.OnJoinCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.LookupCommand());
        meteordevelopment.meteorclient.commands.Commands.add(new com.sacdj.reachthrough.commands.DevCommand());
        meteordevelopment.meteorclient.MeteorClient.EVENT_BUS.subscribe(new ActivationWatchdog());
        meteordevelopment.meteorclient.MeteorClient.EVENT_BUS.subscribe(new Engineer());
        meteordevelopment.meteorclient.MeteorClient.EVENT_BUS.subscribe(com.sacdj.reachthrough.hud.HudHideKeys.LISTENER);
        meteordevelopment.meteorclient.MeteorClient.EVENT_BUS.subscribe(Stations.LISTENER);
        com.sacdj.reachthrough.hud.Huds.register();
        com.sacdj.reachthrough.alerts.AlertsUi.install();
        com.sacdj.reachthrough.hud.HudFreeMove.install();
        FreecamCollision.install();
        // Modules that show messages on their own get show-messages (and use the Warnings HUD).
        OnlyOnPlot.install();
        BlockDrops.install();
        ModuleMarks.install();
        OverlayColors.install();
        Notices.install(com.sacdj.reachthrough.modules.ShovelGuard.class, com.sacdj.reachthrough.modules.BlockGuard.class,
            com.sacdj.reachthrough.modules.Extras.class, com.sacdj.reachthrough.modules.FallPreventer.class, com.sacdj.reachthrough.modules.DiscordRpc.class,
            com.sacdj.reachthrough.modules.LineGuard.class, com.sacdj.reachthrough.modules.GuiHelpers.class, com.sacdj.reachthrough.modules.ClearSlots.class,
            com.sacdj.reachthrough.modules.LayerGuard.class, com.sacdj.reachthrough.modules.OnJoinDf.class, com.sacdj.reachthrough.modules.MineArea.class,
            com.sacdj.reachthrough.modules.HornPlayer.class, com.sacdj.reachthrough.modules.Snowball.class);
        BreakIndicatorsNoEsp.install();
        BreakColors.install();
        BlockSelectionThickness.install();
        SelectionColorSync.install();
        AutoClickerSpam.install();
        ChatCopy.install();
        HideReloadScreen.install();
        ChatStackGuard.install();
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
