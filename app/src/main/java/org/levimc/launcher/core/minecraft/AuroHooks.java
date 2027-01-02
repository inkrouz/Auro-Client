package org.levimc.launcher.core.minecraft;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

/** Native game hooks of AuroClient. A failure never stops the game from starting. */
public final class AuroHooks {
    private static native int nativeInstall();
    private static native int nativeState();
    private static native int nativePatched();
    private static native String nativeBuildId();

    private static boolean watching;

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
                "РП-хук: кнопка + не пропатчена"};
        show(main, app, result == 0
                ? messages[result] + " (проверок: " + nativePatched() + ")" : messages[result] + " (сборка " + nativeBuildId() + ")");
        if (result == 0) watch(main, app);
    }

    /** Reports every time the game builds its settings screen. */
    private static synchronized void watch(Handler main, Context app) {
        if (watching) return;
        watching = true;
        main.post(new Runnable() {
            private int seen;

            @Override
            public void run() {
                int state = nativeState();
                if (state >> 2 != seen) {
                    seen = state >> 2;
                    show(main, app, "РП-хук: сработал, global=" + (state & 1)
                            + " reload=" + ((state >> 1) & 1));
                }
                main.postDelayed(this, 1000);
            }
        });
    }

    private static void show(Handler main, Context app, String text) {
        main.post(() -> Toast.makeText(app, text, Toast.LENGTH_LONG).show());
    }
}
