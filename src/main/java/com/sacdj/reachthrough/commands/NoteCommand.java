package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.hud.NotesHud;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.hud.Hud;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** .note &lt;text&gt; adds a note to the Notes HUD; .note remove &lt;number or text&gt;; .note clear; .note lists them. */
public class NoteCommand extends Command {
    public NoteCommand() {
        super("note", "Notes on screen (Notes HUD element): .note <text> / .note remove <number or text> / .note clear", "notes");
    }

    /** The Notes element; one is added to the HUD (top left) if there's none yet. */
    private NotesHud hud() {
        NotesHud n = NotesHud.first();
        if (n == null) {
            Hud.get().add(NotesHud.INFO, 4, 60);
            n = NotesHud.first();
            if (n != null) info("Added the Notes HUD element (move it in the HUD editor).");
        }
        return n;
    }

    private void set(NotesHud n, List<String> list) {
        n.notes.set(list);
        Hud.get().save();
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            NotesHud n = NotesHud.first();
            List<String> list = n == null ? List.of() : n.notes.get();
            if (list.isEmpty()) info("No notes. Add one with .note <text>, e.g. .note Magnesium = Basalt");
            else for (int i = 0; i < list.size(); i++) info("%d. %s", i + 1, list.get(i));
            return SINGLE_SUCCESS;
        });
        builder.then(literal("clear").executes(ctx -> {
            NotesHud n = NotesHud.first();
            if (n != null) set(n, new ArrayList<>());
            info("Notes cleared.");
            return SINGLE_SUCCESS;
        }));
        builder.then(literal("remove").then(argument("note", StringArgumentType.greedyString())
            .suggests((ctx, b) -> {
                NotesHud n = NotesHud.first();
                if (n != null) for (String s : n.notes.get()) if (s.toLowerCase(Locale.ROOT).startsWith(b.getRemaining().toLowerCase(Locale.ROOT))) b.suggest(s);
                return b.buildFuture();
            })
            .executes(ctx -> {
                NotesHud n = NotesHud.first();
                String q = StringArgumentType.getString(ctx, "note").trim();
                if (n == null || n.notes.get().isEmpty()) { error("No notes."); return SINGLE_SUCCESS; }
                List<String> list = new ArrayList<>(n.notes.get());
                String gone = null;
                try {
                    int i = Integer.parseInt(q) - 1;
                    if (i >= 0 && i < list.size()) gone = list.remove(i);
                } catch (NumberFormatException e) {
                    String low = q.toLowerCase(Locale.ROOT);
                    for (int i = 0; i < list.size() && gone == null; i++) if (list.get(i).toLowerCase(Locale.ROOT).contains(low)) gone = list.remove(i);
                }
                if (gone == null) { error("No note matches \"%s\".", q); return SINGLE_SUCCESS; }
                set(n, list);
                info("Removed: %s", gone);
                return SINGLE_SUCCESS;
            })));
        builder.then(argument("text", StringArgumentType.greedyString()).executes(ctx -> {
            NotesHud n = hud();
            if (n == null) { error("Couldn't add the Notes HUD element: add it in the HUD editor."); return SINGLE_SUCCESS; }
            List<String> list = new ArrayList<>(n.notes.get());
            list.add(StringArgumentType.getString(ctx, "text").trim());
            set(n, list);
            info("Note added (%d).", list.size());
            return SINGLE_SUCCESS;
        }));
    }
}
