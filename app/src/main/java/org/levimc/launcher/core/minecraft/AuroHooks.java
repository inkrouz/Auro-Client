package org.levimc.launcher.core.minecraft;

import android.util.Log;

/** Native game hooks of AuroClient. A failure never stops the game from starting. */
public final class AuroHooks {
    private static native boolean nativeInstall();

    public static void install() {
        try {
            System.loadLibrary("aurohooks");
            if (!nativeInstall()) Log.w("AuroHooks", "In-world resource settings are unavailable");
        } catch (Throwable error) {
            Log.w("AuroHooks", "Cannot install hooks", error);
        }
    }
}
