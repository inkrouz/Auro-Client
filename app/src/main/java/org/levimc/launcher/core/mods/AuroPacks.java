package org.levimc.launcher.core.mods;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.levimc.launcher.core.minecraft.LauncherApplication;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Swing and particle packs built into the launcher. They are placed in the AuroClient module's
 * resource pack folder, which the launcher installs and activates on game start.
 */
public final class AuroPacks {
    public static final String[] SWING_IDS = {"", "soft", "chop", "side", "stab", "small"};
    public static final String[] SWING_NAMES = {"Обычная", "Мягкий", "Рубящий", "Боковой", "Укол", "Короткий"};

    public static final String[] EXTRA_IDS = {"no_clouds", "no_weather", "no_overlay", "crit_sound", "chat_right"};
    public static final String[] EXTRA_NAMES = {"Без облаков", "Без дождя и снега", "Без виньетки и тыквы", "Свой звук удара", "Чат справа сверху"};

    public static SharedPreferences prefs() {
        return LauncherApplication.getContext().getSharedPreferences("auro_packs", Context.MODE_PRIVATE);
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
        } catch (IOException | RuntimeException e) {
            Log.w("AuroPacks", "Cannot update packs", e);
        }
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
