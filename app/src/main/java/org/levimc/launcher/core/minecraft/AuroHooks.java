package org.levimc.launcher.core.minecraft;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import org.levimc.launcher.core.mods.AuroPacks;
import org.levimc.launcher.preloader.PreloaderInput;
import org.levimc.launcher.util.MinecraftUriHandler;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Native game hooks of AuroClient. A failure never stops the game from starting. */
public final class AuroHooks {
    private static native int nativeInstall();
    private static native int nativeState();
    private static native void nativeLeftSettings();
    private static native void nativeLeftHud();
    private static native String nativeBuildId();

    private static native boolean nativeSetPatched(boolean on);

    private static boolean watching;
    private static boolean installed;
    private static boolean editing = true;

    public static boolean isInstalled() { return installed; }

    /** True while global packs can be added and activated from inside a world. */
    public static boolean isEditing() { return editing; }

    public static boolean setEditing(boolean on) {
        if (!installed || !nativeSetPatched(on)) return false;
        editing = on;
        return true;
    }

    public static void install(Context context) {
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        int result;
        try {
            System.loadLibrary("aurohooks");
            result = nativeInstall();
        } catch (Throwable error) {
            Log.w("AuroHooks", "Cannot install hooks", error);
            show(main, app, "РП-хук: ошибка " + error.getClass().getSimpleName());
            return;
        }
        String[] messages = {"РП-хук: установлен", "РП-хук: игра не найдена",
                "РП-хук: другая версия игры", "РП-хук: не удалось поставить",
                "РП-хук: не перехвачена проверка игры"};
        show(main, app, result == 0 ? messages[result] : messages[result] + " (сборка " + nativeBuildId() + ")");
        installed = result == 0;
        if (installed) watch(main, app);
    }

    /** Reports every time the game builds its settings screen. */
    private static synchronized void watch(Handler main, Context app) {
        if (watching) return;
        watching = true;
        main.post(new Runnable() {
            private int seen;
            private boolean leftHud;
            private int onHud;
            private String packs;

            @Override
            public void run() {
                int state = nativeState();
                if (state >> 2 != seen) {
                    seen = state >> 2;
                    leftHud = false;
                    onHud = 0;
                    show(main, app, "РП-хук: сработал, global=" + (state & 1)
                            + " reload=" + ((state >> 1) & 1));
                }
                // Back in the game for 3 seconds after the settings: the packs have been
                // applied, so the game gets its real answer again.
                if (!PreloaderInput.isHudScreenOpen()) {
                    if (seen > 0) nativeLeftHud();
                    if (!leftHud) packs = globalPacks();
                    leftHud = true;
                    onHud = 0;
                } else if (leftHud && ++onHud == 15) {
                    // Not switched off any more: the game reuses the settings screen.
                    leftHud = false;
                    if (packs != null && !packs.equals(globalPacks())) {
                        restartWithPacks(app);
                        return;
                    }
                }
                main.postDelayed(this, 200);
            }
        });
    }

    private static String globalPacks() {
        StringBuilder text = new StringBuilder();
        for (File dir : BundledResourcePackInstaller.gameDataDirs()) {
            try {
                text.append(new String(Files.readAllBytes(
                        new File(dir, "minecraftpe/global_resource_packs.json").toPath()),
                        StandardCharsets.UTF_8).replaceAll("\\s", ""));
            } catch (IOException missing) {
                text.append('-');
            }
        }
        return text.toString();
    }

    /** Reopens the world saved in the last 3 minutes, else the last server used in the Packs page. */
    private static void restartWithPacks(Context app) {
        File world = null;
        long newest = System.currentTimeMillis() - 180_000;
        for (File dir : BundledResourcePackInstaller.gameDataDirs()) {
            File[] worlds = new File(dir, "minecraftWorlds").listFiles(File::isDirectory);
            if (worlds == null) continue;
            for (File candidate : worlds) {
                long saved = new File(candidate, "level.dat").lastModified();
                File[] db = new File(candidate, "db").listFiles();
                if (db != null) for (File file : db) saved = Math.max(saved, file.lastModified());
                if (saved > newest) {
                    newest = saved;
                    world = candidate;
                }
            }
        }
        String uri = null;
        String server = AuroPacks.prefs().getString("last_server", "");
        if (world != null) {
            uri = MinecraftUriHandler.SCHEME + "://" + MinecraftUriHandler.ACTION_CONNECT
                    + "/?localLevelId=" + Uri.encode(world.getName());
        } else if (!server.isEmpty()) {
            int colon = server.lastIndexOf(':');
            uri = MinecraftUriHandler.buildConnectServer(colon < 0 ? server : server.substring(0, colon),
                    colon < 0 ? 19132 : Integer.parseInt(server.substring(colon + 1))).toString();
        }
        Toast.makeText(app, "Паки изменены, перезапускаю игру…", Toast.LENGTH_LONG).show();
        MinecraftForegroundService.Companion.stop(app);
        MinecraftProcessRestarter.INSTANCE.restartIntoGame(app, uri);
    }

    private static void show(Handler main, Context app, String text) {
        main.post(() -> Toast.makeText(app, text, Toast.LENGTH_LONG).show());
    }
}
