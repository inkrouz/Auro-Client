package org.levimc.launcher.core.minecraft;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import org.levimc.launcher.preloader.PreloaderInput;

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
                    leftHud = true;
                    onHud = 0;
                } else if (leftHud && ++onHud == 15) {
                    // Not switched off any more: the game reuses the settings screen.
                    leftHud = false;
                }
                main.postDelayed(this, 200);
            }
        });
    }

    private static void show(Handler main, Context app, String text) {
        main.post(() -> Toast.makeText(app, text, Toast.LENGTH_LONG).show());
    }
}
