package net.vroidmodel.core.anim;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class AnimationLibrary {
   public static final String[] BUILTIN = new String[]{
      "idle", "walk", "run", "walkBackwards", "walkLeft", "walkRight", "sneakIdle", "sneakForward", "swim", "flying", "sit", "rideMob", "swordAttack", "block"
   };
   public static final String[] OPTIONAL = new String[]{"jump"};
   private final Map<String, AnimationClip> clips = new HashMap<>();
   public final List<String> errors = new ArrayList<>();
   public final Map<String, String> overrides = new LinkedHashMap<>();
   public final List<String> notes = new ArrayList<>();

   public static String[] knownNames() {
      String[] all = Arrays.copyOf(BUILTIN, BUILTIN.length + OPTIONAL.length);
      System.arraycopy(OPTIONAL, 0, all, BUILTIN.length, OPTIONAL.length);
      return all;
   }

   public AnimationClip get(String name) {
      return this.clips.get(name.toLowerCase(Locale.ROOT));
   }

   public boolean has(String name) {
      return this.clips.containsKey(name.toLowerCase(Locale.ROOT));
   }

   public int size() {
      return this.clips.size();
   }

   public void put(AnimationClip c) {
      this.clips.put(c.name.toLowerCase(Locale.ROOT), c);
   }

   public AnimationLibrary putAll(AnimationLibrary other) {
      this.clips.putAll(other.clips);
      this.overrides.putAll(other.overrides);
      return this;
   }

   public AnimationLibrary copy() {
      AnimationLibrary l = new AnimationLibrary();
      l.clips.putAll(this.clips);
      l.overrides.putAll(this.overrides);
      return l;
   }

   public static AnimationLibrary builtin() {
      AnimationLibrary l = new AnimationLibrary();

      for (String n : BUILTIN) {
         try (InputStream in = AnimationLibrary.class.getResourceAsStream("/assets/vroidmodel/animations/" + n + ".vanim")) {
            if (in != null) {
               l.put(AnimationClip.read(n, in));
            } else {
               l.errors.add("built-in animation missing: " + n);
            }
         } catch (IOException e) {
            l.errors.add(n + ": " + e.getMessage());
         }
      }

      return l;
   }

   public AnimationLibrary loadFolder(Path dir) {
      if (dir != null && Files.isDirectory(dir)) {
         List<Path> vanims = new ArrayList<>();
         List<Path> fbxs = new ArrayList<>();

         try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
               String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
               if (Files.isRegularFile(p)) {
                  if (lower.endsWith(".vanim")) {
                     vanims.add(p);
                  } else if (lower.endsWith(".fbx")) {
                     fbxs.add(p);
                  }
               }
            }
         } catch (IOException e) {
            this.errors.add(dir + ": " + e.getMessage());
            return this;
         }

         vanims.sort(null);
         fbxs.sort(null);
         String folder = dir.getFileName() == null ? dir.toString() : dir.getFileName().toString();

         for (Path p : vanims) {
            String fn = p.getFileName().toString();
            String name = FbxAnimationConverter.clipName(fn);

            try (InputStream in = Files.newInputStream(p)) {
               this.put(AnimationClip.read(name, in));
               this.overrides.put(name, folder + "/" + fn);
               if (!FbxAnimationConverter.isKnownName(name)) {
                  this.notes.add(folder + "/" + fn + ": \"" + name + "\" is not an animation the mod uses " + Arrays.toString(knownNames()));
               }
            } catch (IOException e) {
               this.errors.add(folder + "/" + fn + ": " + e.getMessage());
            }
         }

         for (Path p : fbxs) {
            String fn = p.getFileName().toString();
            String name = FbxAnimationConverter.clipName(fn);

            try {
               AnimationClip c = FbxAnimationConverter.convert(name, Files.readAllBytes(p), !name.equals("swordAttack") && !name.equals("jump"));
               this.put(c);
               this.overrides.put(name, folder + "/" + fn);
               if (!FbxAnimationConverter.isKnownName(name)) {
                  this.notes.add(folder + "/" + fn + ": \"" + name + "\" is not an animation the mod uses " + Arrays.toString(knownNames()));
               }
            } catch (IOException | RuntimeException e) {
               this.errors.add(folder + "/" + fn + ": " + e.getMessage());
            }
         }

         return this;
      } else {
         return this;
      }
   }
}
