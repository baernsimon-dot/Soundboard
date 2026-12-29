package dev.soundboard;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;

public class SoundboardScreen extends Screen {
    private static final int COLUMNS = 3;
    private int page;
    private String url = "";
    private String status = "Dateien hier ins Fenster ziehen oder Link einfügen";

    public SoundboardScreen() {
        super(Component.literal("Soundboard"));
    }

    @Override
    protected void init() {
        int left = width / 2 - 155;

        EditBox box = new EditBox(font, left, 24, 230, 20, Component.literal("Link"));
        box.setMaxLength(1000);
        box.setValue(url);
        box.setHint(Component.literal("https://.../sound.mp3"));
        box.setResponder(value -> url = value);
        addRenderableWidget(box);
        button("Laden", left + 235, 24, 75, () -> {
            String link = url;
            run("Lade herunter...", () -> {
                Library.download(link);
                return "Sound gespeichert";
            });
        });

        List<Path> sounds = Library.list();
        int rows = Math.max(1, (height - 130) / 22);
        int perPage = rows * COLUMNS;
        int pages = Math.max(1, (sounds.size() + perPage - 1) / perPage);
        page = Math.clamp(page, 0, pages - 1);
        for (int i = 0; i < perPage && page * perPage + i < sounds.size(); i++) {
            Path file = sounds.get(page * perPage + i);
            String name = file.getFileName().toString();
            name = name.substring(0, name.lastIndexOf('.'));
            if (name.length() > 16) name = name.substring(0, 15) + "…";
            int x = left + (i % COLUMNS) * 104;
            int y = 52 + (i / COLUMNS) * 22;
            button(name, x, y, 80, () -> run("Spiele...", () -> {
                VoicePlugin.play(Library.decode(file));
                return "Läuft: " + file.getFileName();
            }));
            button("✕", x + 82, y, 20, () -> {
                // Zweiter Klick zum Löschen, damit nichts aus Versehen verschwindet.
                if (status.equals("Nochmal ✕ zum Löschen: " + file.getFileName())) {
                    try {
                        Files.deleteIfExists(file);
                        status = "Gelöscht";
                    } catch (Exception e) {
                        status = "Fehler: " + e.getMessage();
                    }
                    rebuildWidgets();
                } else {
                    status = "Nochmal ✕ zum Löschen: " + file.getFileName();
                }
            });
        }

        int bottom = height - 52;
        button("■ Stopp", left, bottom, 70, VoicePlugin::stop);
        button("Leiser", left + 74, bottom, 50, () -> volume(-0.1F));
        button("Lauter", left + 128, bottom, 50, () -> volume(0.1F));
        button(VoicePlugin.hearSelf ? "Selbst hören: An" : "Selbst hören: Aus", left + 182, bottom, 128, () -> {
            VoicePlugin.hearSelf = !VoicePlugin.hearSelf;
            rebuildWidgets();
        });
        button("<", left, bottom + 24, 30, () -> { page--; rebuildWidgets(); });
        button(">", left + 34, bottom + 24, 30, () -> { page++; rebuildWidgets(); });
        button("Ordner öffnen", left + 74, bottom + 24, 104, () -> Util.getPlatform().openPath(Library.DIR));
        button("Aktualisieren", left + 182, bottom + 24, 128, this::rebuildWidgets);
    }

    private void button(String text, int x, int y, int w, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, w, 20).build());
    }

    private void volume(float change) {
        VoicePlugin.volume = Math.clamp(VoicePlugin.volume + change, 0.1F, 1F);
        status = "Lautstärke: " + Math.round(VoicePlugin.volume * 100) + " %";
    }

    // Laden und Dekodieren im Hintergrund, damit das Spiel nicht hängt.
    private void run(String busy, Callable<String> task) {
        status = busy;
        CompletableFuture.runAsync(() -> {
            String result;
            try {
                result = task.call();
            } catch (Exception e) {
                result = "Fehler: " + e.getMessage();
            }
            String message = result;
            minecraft.execute(() -> {
                status = message;
                if (minecraft.screen == this) rebuildWidgets();
            });
        });
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        run("Importiere...", () -> {
            for (Path file : files) Library.importFile(file);
            return files.size() + " Datei(en) importiert";
        });
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFFFF);
        graphics.drawCenteredString(font, status, width / 2, height - 66, 0xFFAAAAAA);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
