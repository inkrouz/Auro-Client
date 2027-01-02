package org.levimc.launcher.core.mods;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.util.Log;

import org.levimc.launcher.core.minecraft.LauncherApplication;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Swing and particle packs built into the launcher. They are placed in the AuroClient module's
 * resource pack folder, which the launcher installs and activates on game start.
 */
public final class AuroPacks {
    public static final String[] SWING_IDS = {"", "soft", "chop", "side", "stab", "small", "spin", "uppercut", "smash", "push", "slash", "wave", "twist", "lift", "shake"};
    public static final String[] SWING_NAMES = {"Обычная", "Мягкий", "Рубящий", "Боковой", "Укол", "Короткий", "Вращение", "Апперкот", "Сокрушение", "Толчок", "Косой", "Волна", "Кручение", "Подброс", "Тряска"};

    public static final String[] EXTRA_IDS = {"no_clouds", "no_weather", "no_overlay", "crit_sound", "chat_right", "hit_ring"};
    public static final String[] EXTRA_NAMES = {"Без облаков", "Без дождя и снега", "Без виньетки и тыквы", "Свой звук удара", "Чат справа сверху", "PvP-кольцо при крите"};

    public static SharedPreferences prefs() {
        return LauncherApplication.getContext().getSharedPreferences("auro_packs", Context.MODE_PRIVATE);
    }

    private static final String[][] BOOST = {{"gfx_viewdistance", "96"}, {"gfx_fancyskies", "0"},
            {"gfx_smoothlighting", "0"}, {"gfx_transparentleaves", "0"}, {"gfx_msaa", "1"}, {"gfx_vsync", "0"}};

    /** Lowers heavy video settings in options.txt, or puts the saved values back. Only existing keys change. */
    public static void boost(File options, boolean on) throws IOException {
        java.util.List<String> lines = Files.readAllLines(options.toPath(), StandardCharsets.UTF_8);
        SharedPreferences.Editor editor = prefs().edit();
        for (int i = 0; i < lines.size(); i++) {
            for (String[] setting : BOOST) {
                if (!lines.get(i).startsWith(setting[0] + ":")) continue;
                String saved = "saved_" + setting[0];
                if (on) {
                    if (!prefs().contains(saved)) editor.putString(saved, lines.get(i).substring(setting[0].length() + 1));
                    lines.set(i, setting[0] + ":" + setting[1]);
                } else if (prefs().contains(saved)) {
                    lines.set(i, setting[0] + ":" + prefs().getString(saved, ""));
                    editor.remove(saved);
                }
            }
        }
        Files.write(options.toPath(), lines, StandardCharsets.UTF_8);
        editor.putBoolean("max_fps", on).apply();
    }

    public static void apply(File modsDir) {
        if (modsDir == null) return;
        File root = new File(modsDir, "AuroClient/resources/minecraft_resource_packs");
        try {
            String swing = prefs().getString("swing", "");
            replace(new File(root, "auro_swing"), swing.isEmpty() ? null : "auro/swing_" + swing + ".zip");
            replace(new File(root, "auro_particles"),
                    prefs().getBoolean("low_particles", false) ? "auro/particles.zip" : null);
            for (String id : EXTRA_IDS) {
                replace(new File(root, "auro_" + id), prefs().getBoolean(id, false) ? "auro/" + id + ".zip" : null);
            }
            extras(root);
        } catch (IOException | RuntimeException e) {
            Log.w("AuroPacks", "Cannot update packs", e);
        }
    }

    public static File customCrit() {
        return new File(LauncherApplication.getContext().getFilesDir(), "auro_crit.ogg");
    }

    private static void extras(File root) throws IOException {
        SharedPreferences p = prefs();
        // The game hides "+" inside a world (#can_move is false); this pack always shows it.
        File ui = new File(root, "auro_ui");
        delete(ui);
        write(new File(ui, "ui/resource_packs_screen.json"),
                "{\"namespace\":\"resource_packs\",\"selected_pack_plus_button@resource_packs.selected_pack_movement_button\":{\"$visible_binding_name\":\"\"}}");
        manifest(ui, "Auro Global Packs Button");

        File clean = new File(root, "auro_clean");
        delete(clean);
        String[][] toggles = {{"no_clouds", "textures/environment/clouds.png"},
                {"no_weather", "textures/environment/weather.png"},
                {"no_vignette", "textures/misc/vignette.png"},
                {"no_pumpkin", "textures/misc/pumpkinblur.png"}};
        for (String[] toggle : toggles) {
            if (!p.getBoolean(toggle[0], false)) continue;
            File out = new File(clean, toggle[1]);
            Files.createDirectories(out.getParentFile().toPath());
            Bitmap empty = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
            try (OutputStream stream = Files.newOutputStream(out.toPath())) {
                empty.compress(Bitmap.CompressFormat.PNG, 100, stream);
            }
            empty.recycle();
        }
        if (clean.exists()) manifest(clean, "Auro Clean");

        File crit = new File(root, "auro_crit");
        delete(crit);
        String sound = p.getString("crit", "");
        if (!sound.isEmpty()) {
            File out = new File(crit, "sounds/auro/crit.ogg");
            Files.createDirectories(out.getParentFile().toPath());
            try (InputStream in = sound.equals("custom")
                    ? Files.newInputStream(customCrit().toPath())
                    : LauncherApplication.getContext().getAssets().open("auro/crit_" + sound + ".ogg")) {
                Files.copy(in, out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            write(new File(crit, "sounds/sound_definitions.json"),
                    "{\"format_version\":\"1.14.0\",\"sound_definitions\":{\"game.player.attack.critical\":"
                            + "{\"category\":\"player\",\"sounds\":[\"sounds/auro/crit\"]}}}");
            manifest(crit, "Auro Crit Sound");
        }

        File chat = new File(root, "auro_chat");
        delete(chat);
        if (p.getBoolean("chat_moved", false)) {
            write(new File(chat, "ui/hud_screen.json"),
                    "{\"namespace\":\"hud\",\"root_panel/chat_stack\":{\"offset\":[\""
                            + Math.round(p.getFloat("chat_x", 0) * 100) + "%\",\""
                            + Math.round(p.getFloat("chat_y", 0) * 100) + "%\"],\"bindings\":[]}}");
            manifest(chat, "Auro Chat Position");
        }
    }

    private static void manifest(File pack, String name) throws IOException {
        String header = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)).toString();
        String module = UUID.nameUUIDFromBytes((name + " module").getBytes(StandardCharsets.UTF_8)).toString();
        // Derived from the content: an in-game refresh must not rename a pack the game already knows.
        String version = "[1,0," + contentHash(pack) + "]";
        write(new File(pack, "manifest.json"), "{\"format_version\":2,\"header\":{\"name\":\"" + name
                + "\",\"description\":\"AuroClient\",\"uuid\":\"" + header + "\",\"version\":" + version
                + ",\"min_engine_version\":[1,21,50]},\"modules\":[{\"type\":\"resources\",\"uuid\":\""
                + module + "\",\"version\":" + version + "}]}");
    }

    private static int contentHash(File file) throws IOException {
        File[] children = file.listFiles();
        if (children == null) {
            return file.getName().equals("manifest.json") ? 0
                    : (31 * file.getName().hashCode() + java.util.Arrays.hashCode(Files.readAllBytes(file.toPath()))) & 0xFFFFF;
        }
        java.util.Arrays.sort(children);
        int hash = 1;
        for (File child : children) hash = (31 * hash + contentHash(child)) & 0xFFFFF;
        return hash;
    }

    private static void write(File file, String text) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static void replace(File target, String asset) throws IOException {
        delete(target);
        if (asset == null) return;
        String base = target.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(LauncherApplication.getContext().getAssets().open(asset))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                File out = new File(target, entry.getName());
                if (!out.getCanonicalPath().startsWith(base)) throw new IOException("Bad entry");
                if (entry.isDirectory()) continue;
                Files.createDirectories(out.getParentFile().toPath());
                Files.copy((InputStream) zip, out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void delete(File file) throws IOException {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) delete(child);
        }
        Files.deleteIfExists(file.toPath());
    }
}
