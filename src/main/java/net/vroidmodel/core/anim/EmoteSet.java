package net.vroidmodel.core.anim;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class EmoteSet {
   private final Map<String, EmoteSet.Emote> emotes = new LinkedHashMap<>();
   public final List<String> errors = new ArrayList<>();

   public EmoteSet copy() {
      EmoteSet e = new EmoteSet();
      e.emotes.putAll(this.emotes);
      return e;
   }

   public EmoteSet putAll(EmoteSet other) {
      for (EmoteSet.Emote e : other.emotes.values()) {
         this.put(e);
      }

      return this;
   }

   private void put(EmoteSet.Emote e) {
      this.emotes.keySet().removeIf(k -> k.equalsIgnoreCase(e.name));
      this.emotes.put(e.name, e);
   }

   public EmoteSet.Emote get(String name) {
      if (name == null) {
         return null;
      }

      EmoteSet.Emote e = this.emotes.get(name);
      if (e != null) {
         return e;
      }

      for (EmoteSet.Emote x : this.emotes.values()) {
         if (x.name.equalsIgnoreCase(name)) {
            return x;
         }
      }

      return null;
   }

   public EmoteSet.Emote find(String... names) {
      for (String n : names) {
         EmoteSet.Emote e = this.get(n);
         if (e != null) {
            return e;
         }
      }

      for (String n : names) {
         String q = n.toLowerCase(Locale.ROOT);

         for (EmoteSet.Emote e : this.emotes.values()) {
            if (e.name.toLowerCase(Locale.ROOT).startsWith(q)) {
               return e;
            }
         }
      }

      for (String n : names) {
         String q = n.toLowerCase(Locale.ROOT);

         for (EmoteSet.Emote e : this.emotes.values()) {
            String l = " " + e.name.toLowerCase(Locale.ROOT) + " ";
            if (l.contains(" " + q)) {
               return e;
            }
         }
      }

      return null;
   }

   public List<String> names() {
      List<String> l = new ArrayList<>(this.emotes.keySet());
      l.sort(String.CASE_INSENSITIVE_ORDER);
      return l;
   }

   public int size() {
      return this.emotes.size();
   }

   static Object[] parseName(String fileName) {
      String n = fileName;
      int dot = n.lastIndexOf(46);
      if (dot > 0) {
         n = n.substring(0, dot);
      }

      n = n.replace('_', ' ').trim();
      if (n.toLowerCase(Locale.ROOT).startsWith("generic") && n.length() > 7 && Character.isUpperCase(n.charAt(7))) {
         n = n.substring(7);
      }

      boolean loop = false;
      String lower = n.toLowerCase(Locale.ROOT);

      for (String marker : new String[]{"(loop)", " loop", "[loop]"}) {
         if (lower.endsWith(marker)) {
            loop = true;
            n = n.substring(0, n.length() - marker.length()).trim();
            break;
         }
      }

      if (n.isEmpty()) {
         n = fileName;
      }

      return new Object[]{n, loop};
   }

   public EmoteSet loadFolder(Path dir) {
      if (dir != null && Files.isDirectory(dir)) {
         List<Path> files = new ArrayList<>();

         try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
               String l = p.getFileName().toString().toLowerCase(Locale.ROOT);
               if (Files.isRegularFile(p) && (l.endsWith(".fbx") || l.endsWith(".vanim"))) {
                  files.add(p);
               }
            }
         } catch (IOException e) {
            this.errors.add(dir + ": " + e.getMessage());
            return this;
         }

         files.sort(null);
         String folder = dir.getFileName() == null ? dir.toString() : dir.getFileName().toString();

         for (Path p : files) {
            String fn = p.getFileName().toString();
            Object[] nm = parseName(fn);
            String name = (String)nm[0];
            boolean loop = (Boolean)nm[1];

            try {
               AnimationClip c;
               if (fn.toLowerCase(Locale.ROOT).endsWith(".fbx")) {
                  c = FbxAnimationConverter.convert(name, Files.readAllBytes(p), loop);
               } else {
                  try (InputStream in = Files.newInputStream(p)) {
                     AnimationClip r = AnimationClip.read(name, in);
                     c = AnimationClip.of(name, r.fps, r.frames, r.rootSpeed, loop, r.tracks, r.hips);
                  }
               }

               this.put(new EmoteSet.Emote(name, c, loop));
            } catch (IOException | RuntimeException e) {
               this.errors.add(folder + "/" + fn + ": " + e.getMessage());
            }
         }

         return this;
      } else {
         return this;
      }
   }

   public record Emote(String name, AnimationClip clip, boolean loop) {
   }
}
