package net.vroidmodel.core.social;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Map.Entry;

public final class SocialStore {
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
   public final Path file;
   public final String worldName;
   private final Map<String, SocialState> states;
   public final String loadError;
   private boolean dirty;

   private SocialStore(Path file, String worldName, Map<String, SocialState> states, String loadError) {
      this.file = file;
      this.worldName = worldName;
      this.states = states;
      this.loadError = loadError;
   }

   public static String fileNameFor(String worldFile) {
      String base = worldFile.endsWith(".json") ? worldFile.substring(0, worldFile.length() - 5) : worldFile;
      return base + ".social.json";
   }

   public static SocialStore memory() {
      return new SocialStore(null, "", new LinkedHashMap<>(), null);
   }

   public static SocialStore open(Path dir, String fileName, String worldName) {
      Path file = dir.resolve(fileName);
      Map<String, SocialState> m = new LinkedHashMap<>();
      String error = null;
      if (Files.isRegularFile(file)) {
         try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            if (!text.isEmpty() && text.charAt(0) == '\ufeff') {
               text = text.substring(1);
            }

            SocialStore.Data d = (SocialStore.Data)GSON.fromJson(text, (new TypeToken<SocialStore.Data>() {}).getType());
            if (d != null && d.characters != null) {
               for (Entry<String, SocialState> e : d.characters.entrySet()) {
                  SocialState s = e.getValue();
                  if (s != null) {
                     if (s.affinity == null) {
                        s.affinity = new LinkedHashMap<>();
                     }

                     if (s.known == null) {
                        s.known = new LinkedHashMap<>();
                     }

                     if (s.memories == null) {
                        s.memories = new ArrayList<>();
                     }

                     if (s.lastTalk == null) {
                        s.lastTalk = new LinkedHashMap<>();
                     }

                     s.memories.removeIf(Objects::isNull);
                     m.put(e.getKey(), s);
                  }
               }
            }
         } catch (Exception e) {
            error = file.getFileName() + " has an error and was ignored: " + e.getMessage();
         }
      }

      return new SocialStore(file, worldName, m, error);
   }

   public synchronized SocialState get(String uuid) {
      return this.states.computeIfAbsent(uuid, k -> {
         this.dirty = true;
         return new SocialState();
      });
   }

   public synchronized SocialState peek(String uuid) {
      return this.states.get(uuid);
   }

   public synchronized void markDirty() {
      this.dirty = true;
   }

   public synchronized int size() {
      return this.states.size();
   }

   public synchronized void saveIfDirty() {
      if (this.dirty) {
         this.save();
      }
   }

   public synchronized void save() {
      this.dirty = false;
      if (this.loadError == null && this.file != null) {
         try {
            Files.createDirectories(this.file.getParent());
            SocialStore.Data d = new SocialStore.Data();
            d.world = this.worldName;

            for (Entry<String, SocialState> e : this.states.entrySet()) {
               SocialState s = e.getValue();
               if (s.name != null || !s.affinity.isEmpty() || !s.known.isEmpty() || !s.memories.isEmpty()) {
                  d.characters.put(e.getKey(), s);
               }
            }

            Files.writeString(this.file, GSON.toJson(d), StandardCharsets.UTF_8);
         } catch (IOException e) {
            System.err.println("[vroidmodel] could not write " + this.file + ": " + e);
         }
      }
   }

   static final class Data {
      String world = "";
      Map<String, SocialState> characters = new LinkedHashMap<>();
   }
}
