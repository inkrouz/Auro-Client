package org.levimc.launcher.ui.dialogs;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;

import org.levimc.launcher.core.mods.AuroPacks;
import org.levimc.launcher.core.versions.GameVersion;
import org.levimc.launcher.core.versions.VersionManager;
import org.levimc.launcher.util.LauncherStorage;

/** All AuroClient switches in one window; changes apply on the next game start. */
public final class AuroSettingsDialog {
    private static final String[] CRIT_IDS = {"", "bell", "punch", "custom"};
    private static final String[] CRIT_NAMES = {"Обычный", "Звон", "Удар", "Свой файл .ogg"};

    public static void show(Activity activity, Runnable apply, Runnable pickCrit) {
        SharedPreferences prefs = AuroPacks.prefs();
        float dp = activity.getResources().getDisplayMetrics().density;
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * dp);
        list.setPadding(pad, pad / 2, pad, pad / 2);

        maxFps(activity, list);
        toggle(activity, list, apply, "low_particles", "Меньше частиц");
        toggle(activity, list, apply, "hit_ring", "PvP-кольцо при крите");
        toggle(activity, list, apply, "no_clouds", "Без облаков");
        toggle(activity, list, apply, "no_weather", "Без дождя и снега");
        toggle(activity, list, apply, "no_vignette", "Без затемнения по краям");
        toggle(activity, list, apply, "no_pumpkin", "Без тыквы на экране");

        button(activity, list, "Анимация удара", () -> choose(activity, "Анимация удара",
                AuroPacks.SWING_NAMES, AuroPacks.SWING_IDS, "swing", apply, null));
        button(activity, list, "Звук крита", () -> choose(activity, "Звук крита",
                CRIT_NAMES, CRIT_IDS, "crit", apply, pickCrit));
        button(activity, list, "Переместить чат", () -> moveChat(activity, apply));

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        new MaterialAlertDialogBuilder(activity).setTitle("Функции Auro").setView(scroll)
                .setPositiveButton("Готово", null).show();
    }

    private static void toggle(Activity activity, LinearLayout list, Runnable apply, String key, String title) {
        SwitchMaterial view = new SwitchMaterial(activity);
        view.setText(title);
        view.setChecked(AuroPacks.prefs().getBoolean(key, false));
        view.setOnCheckedChangeListener((button, checked) -> {
            AuroPacks.prefs().edit().putBoolean(key, checked).apply();
            apply.run();
        });
        list.addView(view);
    }

    private static void maxFps(Activity activity, LinearLayout list) {
        SwitchMaterial view = new SwitchMaterial(activity);
        view.setText("Максимальный FPS (графика ниже)");
        view.setChecked(AuroPacks.prefs().getBoolean("max_fps", false));
        view.setOnCheckedChangeListener((button, checked) -> {
            if (checked == AuroPacks.prefs().getBoolean("max_fps", false)) return;
            try {
                java.io.File options = optionsFile(activity);
                if (options == null || !options.isFile()) throw new java.io.IOException("options.txt not found");
                AuroPacks.boost(options, checked);
            } catch (java.io.IOException e) {
                android.widget.Toast.makeText(activity, "Сначала один раз запусти игру", android.widget.Toast.LENGTH_LONG).show();
                button.setChecked(!checked);
            }
        });
        list.addView(view);
    }

    private static java.io.File optionsFile(Activity activity) {
        GameVersion version = VersionManager.get(activity).getSelectedVersion();
        if (version == null) return null;
        java.io.File file = null;
        for (boolean external : new boolean[]{false, true}) {
            file = new java.io.File(LauncherStorage.getStorageGameDataDir(activity,
                    version.getStorageProfileId(), version.versionIsolation, external), "minecraftpe/options.txt");
            if (file.isFile()) break;
        }
        return file;
    }

    private static void button(Activity activity, LinearLayout list, String title, Runnable action) {
        Button view = new Button(activity);
        view.setText(title);
        view.setOnClickListener(v -> action.run());
        list.addView(view);
    }

    private static void choose(Activity activity, String title, String[] names, String[] ids,
                               String key, Runnable apply, Runnable custom) {
        int current = Math.max(0, java.util.Arrays.asList(ids).indexOf(AuroPacks.prefs().getString(key, "")));
        new MaterialAlertDialogBuilder(activity).setTitle(title)
                .setSingleChoiceItems(names, current, (dialog, which) -> {
                    dialog.dismiss();
                    if ("custom".equals(ids[which]) && custom != null) {
                        custom.run();
                        return;
                    }
                    AuroPacks.prefs().edit().putString(key, ids[which]).apply();
                    apply.run();
                }).show();
    }

    @SuppressLint("ClickableViewAccessibility")
    private static void moveChat(Activity activity, Runnable apply) {
        SharedPreferences prefs = AuroPacks.prefs();
        float dp = activity.getResources().getDisplayMetrics().density;
        int width = (int) (280 * dp);
        int height = width * 9 / 20;
        int chatWidth = width * 2 / 5;
        int chatHeight = height * 3 / 10;

        FrameLayout screen = new FrameLayout(activity);
        screen.setBackgroundColor(Color.rgb(40, 40, 48));
        TextView chat = new TextView(activity);
        chat.setText("Чат");
        chat.setTextColor(Color.WHITE);
        chat.setGravity(Gravity.CENTER);
        chat.setBackgroundColor(Color.argb(200, 200, 60, 130));
        screen.addView(chat, new FrameLayout.LayoutParams(chatWidth, chatHeight));
        chat.setX(prefs.getFloat("chat_x", 0) * width);
        chat.setY(prefs.getFloat("chat_y", 0) * height);
        screen.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) v.getParent().requestDisallowInterceptTouchEvent(true);
            chat.setX(Math.max(0, Math.min(width - chatWidth, event.getX() - chatWidth / 2f)));
            chat.setY(Math.max(0, Math.min(height - chatHeight, event.getY() - chatHeight / 2f)));
            return true;
        });

        FrameLayout holder = new FrameLayout(activity);
        holder.addView(screen, new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
        new MaterialAlertDialogBuilder(activity).setTitle("Перетащи чат").setView(holder)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    prefs.edit().putBoolean("chat_moved", true)
                            .putFloat("chat_x", chat.getX() / width)
                            .putFloat("chat_y", chat.getY() / height).apply();
                    apply.run();
                })
                .setNeutralButton("Сбросить", (dialog, which) -> {
                    prefs.edit().remove("chat_moved").remove("chat_x").remove("chat_y").apply();
                    apply.run();
                })
                .setNegativeButton("Отмена", null).show();
    }
}
