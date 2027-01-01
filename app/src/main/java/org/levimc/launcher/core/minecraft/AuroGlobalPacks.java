package org.levimc.launcher.core.minecraft;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The player's imported resource packs and their place in global_resource_packs.json. */
public final class AuroGlobalPacks {
    public static final class Entry {
        public final String name;
        public final boolean active;
        private final String uuid;
        private final JsonArray version;
        private final File root;

        private Entry(String name, String uuid, JsonArray version, File root, boolean active) {
            this.name = name;
            this.uuid = uuid;
            this.version = version;
            this.root = root;
            this.active = active;
        }
    }

    public static List<Entry> list() {
        Map<String, Entry> found = new LinkedHashMap<>();
        for (File root : BundledResourcePackInstaller.gameDirs()) {
            File[] packs = root == null ? null : new File(root, "resource_packs").listFiles(File::isDirectory);
            if (packs == null) continue;
            JsonArray global = read(root);
            for (File pack : packs) {
                if (pack.getName().startsWith("levilauncher_")) continue;
                try {
                    JsonObject header = JsonParser.parseString(text(new File(pack, "manifest.json")))
                            .getAsJsonObject().getAsJsonObject("header");
                    String uuid = header.get("uuid").getAsString();
                    String name = header.get("name").getAsString();
                    if (name.equals("pack.name")) name = localized(pack, name);
                    boolean active = false;
                    for (JsonElement element : global) {
                        if (matches(element, uuid)) active = true;
                    }
                    found.put(uuid, new Entry(name, uuid, header.getAsJsonArray("version"), root, active));
                } catch (Exception broken) {
                    android.util.Log.w("AuroPacks", "Skipping " + pack.getName(), broken);
                }
            }
        }
        return new ArrayList<>(found.values());
    }

    /** Adds the pack on top of the global list, or removes it. */
    public static void toggle(Entry entry) throws IOException {
        JsonArray result = new JsonArray();
        if (!entry.active) {
            JsonObject added = new JsonObject();
            added.addProperty("pack_id", entry.uuid);
            added.add("version", entry.version);
            result.add(added);
        }
        for (JsonElement element : read(entry.root)) {
            if (!matches(element, entry.uuid)) result.add(element);
        }
        File dir = new File(entry.root, "minecraftpe");
        Files.createDirectories(dir.toPath());
        Files.write(new File(dir, "global_resource_packs.json").toPath(),
                result.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static boolean matches(JsonElement element, String uuid) {
        return element.isJsonObject() && element.getAsJsonObject().has("pack_id")
                && element.getAsJsonObject().get("pack_id").getAsString().equalsIgnoreCase(uuid);
    }

    private static JsonArray read(File root) {
        try {
            return JsonParser.parseString(text(new File(root, "minecraftpe/global_resource_packs.json")))
                    .getAsJsonArray();
        } catch (Exception missing) {
            return new JsonArray();
        }
    }

    private static String localized(File pack, String fallback) {
        try {
            for (String line : text(new File(pack, "texts/en_US.lang")).split("\\r?\\n")) {
                if (line.startsWith("pack.name=")) return line.substring(10).trim();
            }
        } catch (IOException ignored) {}
        return pack.getName();
    }

    private static String text(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
