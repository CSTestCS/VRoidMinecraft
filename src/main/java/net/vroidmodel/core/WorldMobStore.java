package net.vroidmodel.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.vroidmodel.config.ModConfig;

public final class WorldMobStore {
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
   public static final String HOLDING = "(mobs from config.json, moved to their world when seen)";
   public static final String HOLDING_FILE = "_from_old_config.json";
   public final Path file;
   public final String worldName;
   private final Map<String, ModConfig.MobAssignment> mobs;
   public final String loadError;

   private WorldMobStore(Path file, String worldName, Map<String, ModConfig.MobAssignment> mobs, String loadError) {
      this.file = file;
      this.worldName = worldName;
      this.mobs = mobs;
      this.loadError = loadError;
   }

   public static String fileNameFor(boolean singleplayer, String id) {
      String s = (id != null && !id.isBlank() ? id : "unknown").toLowerCase(Locale.ROOT);
      StringBuilder b = new StringBuilder(singleplayer ? "sp_" : "mp_");

      for (char c : s.toCharArray()) {
         b.append((c < 'a' || c > 'z') && (c < '0' || c > '9') && c != '.' && c != '-' && c != '_' ? '_' : c);
      }

      return b + ".json";
   }

   public static WorldMobStore memory() {
      return new WorldMobStore(null, "", new LinkedHashMap<>(), null);
   }

   public static WorldMobStore open(Path dir, String fileName, String worldName) {
      Path file = dir.resolve(fileName);
      Map<String, ModConfig.MobAssignment> mobs = new LinkedHashMap<>();
      String error = null;
      if (Files.isRegularFile(file)) {
         try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            if (!text.isEmpty() && text.charAt(0) == '\ufeff') {
               text = text.substring(1);
            }

            WorldMobStore.Data d = (WorldMobStore.Data)GSON.fromJson(text, (new TypeToken<WorldMobStore.Data>() {}).getType());
            if (d != null && d.mobs != null) {
               mobs.putAll(d.mobs);
            }
         } catch (Exception e) {
            error = file.getFileName() + " has an error and was ignored: " + e.getMessage();
         }
      }

      return new WorldMobStore(file, worldName, mobs, error);
   }

   public synchronized ModConfig.MobAssignment get(String uuid) {
      return this.mobs.get(uuid);
   }

   public synchronized void put(String uuid, ModConfig.MobAssignment a) {
      this.mobs.put(uuid, a);
      this.save();
   }

   public synchronized void putQuiet(String uuid, ModConfig.MobAssignment a) {
      this.mobs.put(uuid, a);
   }

   public synchronized boolean remove(String uuid) {
      boolean had = this.mobs.remove(uuid) != null;
      if (had) {
         if (this.mobs.isEmpty()
            && this.file != null
            && this.loadError == null
            && this.worldName.equals("(mobs from config.json, moved to their world when seen)")) {
            try {
               Files.deleteIfExists(this.file);
            } catch (IOException var4) {
            }
         } else {
            this.save();
         }
      }

      return had;
   }

   public synchronized int size() {
      return this.mobs.size();
   }

   public synchronized void save() {
      if (this.loadError == null && this.file != null) {
         try {
            Files.createDirectories(this.file.getParent());
            WorldMobStore.Data d = new WorldMobStore.Data();
            d.world = this.worldName;
            d.mobs = new LinkedHashMap<>(this.mobs);
            Files.writeString(this.file, GSON.toJson(d), StandardCharsets.UTF_8);
         } catch (IOException e) {
            System.err.println("[vroidmodel] could not write " + this.file + ": " + e);
         }
      }
   }

   static final class Data {
      String world = "";
      Map<String, ModConfig.MobAssignment> mobs = new LinkedHashMap<>();
   }
}
