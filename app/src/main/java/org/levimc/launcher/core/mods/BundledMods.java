package org.levimc.launcher.core.mods;

import android.util.Log;

import org.levimc.launcher.core.minecraft.LauncherApplication;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Installs the AuroClient module shipped inside the APK into an instance's mods folder. */
final class BundledMods {
    private static final String VERSION = "1.5.18";

    static void install(File modsDir) {
        File target = new File(modsDir, "AuroClient");
        File marker = new File(target, ".bundled-" + VERSION + "-icon2");
        if (marker.exists()) {
            AuroPacks.apply(modsDir);
            return;
        }
        try (ZipInputStream zip = new ZipInputStream(LauncherApplication.getContext().getAssets().open("bundled/AuroClient.mcmod"))) {
            String root = target.getCanonicalPath() + File.separator;
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                File out = new File(target, entry.getName());
                if (!out.getCanonicalPath().startsWith(root)) throw new IOException("Bad entry");
                if (entry.isDirectory()) continue;
                Files.createDirectories(out.getParentFile().toPath());
                Files.copy((InputStream) zip, out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.createFile(marker.toPath());
            AuroPacks.apply(modsDir);
        } catch (IOException | RuntimeException e) {
            Log.w("BundledMods", "Cannot install AuroClient", e);
        }
    }
}
