package org.levimc.launcher.core.mods.inbuilt.overlay;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.levimc.launcher.core.content.ServerItem;
import org.levimc.launcher.core.content.ServerManager;
import org.levimc.launcher.core.minecraft.BundledResourcePackInstaller;
import org.levimc.launcher.core.minecraft.MinecraftForegroundService;
import org.levimc.launcher.core.minecraft.MinecraftProcessRestarter;
import org.levimc.launcher.core.mods.AuroPacks;
import org.levimc.launcher.util.MinecraftUriHandler;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * In-game pack switcher. Bedrock reads resource packs only while starting, so a new choice is
 * applied by restarting the game and reopening the world or server the player picks.
 */
final class AuroPackPanel {
    private final Activity activity;
    private final Context context;
    private final ModMenuTheme theme;
    private final Runnable next;
    private final LinearLayout rows;
    private final SharedPreferences packs = AuroPacks.prefs();

    /** The list of packs; next opens the destination list. */
    AuroPackPanel(Activity activity, Context context, ModMenuTheme theme, Runnable next) {
        this.activity = activity;
        this.context = context;
        this.theme = theme;
        this.next = next;
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(12), dp(6), dp(12), dp(12));
        choices();
    }

    View view() {
        ScrollView scroll = new ScrollView(context);
        scroll.addView(rows);
        return scroll;
    }

    private void choices() {
        rows.removeAllViews();
        row("Применить и перезайти  →", next);
        row("Отметь паки и нажми кнопку выше: игра перезапустится уже с ними.", null);
        for (org.levimc.launcher.core.minecraft.AuroGlobalPacks.Entry pack
                : org.levimc.launcher.core.minecraft.AuroGlobalPacks.list()) {
            row((pack.active ? "✓ " : "") + "Пак: " + pack.name, () -> {
                try {
                    org.levimc.launcher.core.minecraft.AuroGlobalPacks.toggle(pack);
                } catch (java.io.IOException e) {
                    Toast.makeText(activity, "Не удалось сохранить", Toast.LENGTH_SHORT).show();
                }
                choices();
            });
        }
        toggle("low_particles", "Меньше частиц");
        toggle("hit_ring", "PvP-кольцо при крите");
        toggle("no_clouds", "Без облаков");
        toggle("no_weather", "Без дождя и снега");
        toggle("no_vignette", "Без затемнения по краям");
        toggle("no_pumpkin", "Без тыквы на экране");
        String current = packs.getString("swing", "");
        for (int i = 0; i < AuroPacks.SWING_IDS.length; i++) {
            String id = AuroPacks.SWING_IDS[i];
            row((id.equals(current) ? "✓ " : "") + "Замах: " + AuroPacks.SWING_NAMES[i], () -> {
                packs.edit().putString("swing", id).commit();
                choices();
            });
        }
    }

    private void toggle(String key, String title) {
        boolean on = packs.getBoolean(key, false);
        row((on ? "✓ " : "") + title, () -> {
            packs.edit().putBoolean(key, !on).commit();
            choices();
        });
    }

    /** Replaces the pack list with the places the game can reopen after the restart. */
    AuroPackPanel destinations() {
        rows.removeAllViews();
        row("←  Назад к пакам", next);

        String last = packs.getString("last_server", "");
        EditText address = new EditText(context);
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("Адрес сервера: ip или ip:порт");
        address.setText(last);
        address.setTextSize(14);
        address.setTextColor(theme.text);
        address.setHintTextColor(theme.secondary);
        rows.addView(address, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        row("Зайти по адресу", () -> connect(address.getText().toString().trim()));

        Map<String, String> servers = new LinkedHashMap<>();
        List<File> worlds = new ArrayList<>();
        for (File data : BundledResourcePackInstaller.gameDataDirs()) {
            ServerManager manager = new ServerManager();
            manager.setMinecraftPeDirectory(new File(data, "minecraftpe"));
            for (ServerItem server : manager.getServers()) {
                servers.put(server.ip + ":" + server.port, server.name);
            }
            File[] found = new File(data, "minecraftWorlds").listFiles(w -> new File(w, "level.dat").isFile());
            if (found != null) worlds.addAll(Arrays.asList(found));
        }
        for (Map.Entry<String, String> server : servers.entrySet()) {
            row("Сервер: " + server.getValue(), () -> connect(server.getKey()));
        }
        worlds.sort((a, b) -> Long.compare(new File(b, "level.dat").lastModified(),
                new File(a, "level.dat").lastModified()));
        for (File world : worlds) {
            row("Мир: " + worldName(world), () -> restart(MinecraftUriHandler.SCHEME + "://"
                    + MinecraftUriHandler.ACTION_CONNECT + "/?localLevelId="
                    + android.net.Uri.encode(world.getName())));
        }
        row("Просто в главное меню", () -> restart(null));
        return this;
    }

    private static String worldName(File world) {
        try {
            String name = new String(Files.readAllBytes(new File(world, "levelname.txt").toPath()),
                    StandardCharsets.UTF_8).trim();
            if (!name.isEmpty()) return name;
        } catch (java.io.IOException ignored) {
        }
        return world.getName();
    }

    private void connect(String address) {
        int colon = address.lastIndexOf(':');
        String host = colon < 0 ? address : address.substring(0, colon);
        int port = 19132;
        try {
            if (colon >= 0) port = Integer.parseInt(address.substring(colon + 1));
        } catch (NumberFormatException e) {
            port = -1;
        }
        if (!host.matches("[A-Za-z0-9._-]+") || port < 1 || port > 65535) {
            Toast.makeText(activity, "Проверь адрес сервера", Toast.LENGTH_SHORT).show();
            return;
        }
        packs.edit().putString("last_server", address).commit();
        restart(MinecraftUriHandler.buildConnectServer(host, port).toString());
    }

    private void restart(String uri) {
        Toast.makeText(activity, "Перезапускаю игру с новыми паками…", Toast.LENGTH_LONG).show();
        MinecraftForegroundService.Companion.stop(activity);
        MinecraftProcessRestarter.INSTANCE.restartIntoGame(activity, uri);
    }

    private void row(String title, Runnable action) {
        TextView row = new TextView(context);
        row.setText(title);
        row.setTextSize(14);
        row.setTextColor(action == null ? theme.secondary : theme.text);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        params.topMargin = dp(6);
        if (action != null) {
            row.setBackground(theme.shape(theme.raised, 12, true));
            row.setOnClickListener(v -> action.run());
        }
        rows.addView(row, params);
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
