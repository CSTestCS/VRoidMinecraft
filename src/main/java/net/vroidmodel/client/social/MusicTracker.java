package net.vroidmodel.client.social;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

public final class MusicTracker {
   private static final List<MusicTracker.Source> SOURCES = new ArrayList<>();
   private static final long NOTE_NANOS = 3500000000L;
   private static final long SILENT_DISC_NANOS = 180000000000L;

   private MusicTracker() {
   }

   public static synchronized void onPlay(SoundInstance s) {
      if (s != null && !s.isRelative()) {
         String id = s.getIdentifier() == null ? "" : s.getIdentifier().getPath();
         boolean disc = s.getSource() == SoundSource.RECORDS && id.contains("music_disc");
         boolean note = id.contains("note_block");
         if (disc || note) {
            Vec3 p = new Vec3(s.getX(), s.getY(), s.getZ());
            long now = System.nanoTime();
            SOURCES.removeIf(x -> !x.disc && x.pos.distanceToSqr(p) < 4.0);
            if (SOURCES.size() > 64) {
               SOURCES.remove(0);
            }

            SOURCES.add(new MusicTracker.Source(s, p, disc, now));
         }
      }
   }

   public static synchronized Vec3 near(Vec3 at, double range) {
      long now = System.nanoTime();
      SoundManager sm = Minecraft.getInstance().getSoundManager();
      Vec3 best = null;
      double bd = range * range;

      for (int i = SOURCES.size() - 1; i >= 0; i--) {
         MusicTracker.Source s = SOURCES.get(i);
         boolean alive;
         if (s.disc) {
            boolean active = sm.isActive(s.sound);
            if (active) {
               s.confirmed = true;
            }

            alive = active || !s.confirmed && now - s.lastNanos < 180000000000L;
         } else {
            alive = now - s.lastNanos < 3500000000L;
         }

         if (!alive) {
            SOURCES.remove(i);
         } else {
            double d = s.pos.distanceToSqr(at);
            if (d <= bd) {
               bd = d;
               best = s.pos;
            }
         }
      }

      return best;
   }

   public static synchronized void onStop(SoundInstance s) {
      if (s != null) {
         SOURCES.removeIf(x -> x.sound == s);
      }
   }

   public static synchronized void onStop(Identifier id, SoundSource src) {
      if (src == null || src == SoundSource.RECORDS || src == SoundSource.MASTER) {
         SOURCES.removeIf(x -> id == null || id.equals(x.sound.getIdentifier()));
      }
   }

   public static synchronized boolean any() {
      return !SOURCES.isEmpty();
   }

   public static synchronized void clear() {
      SOURCES.clear();
   }

   private static final class Source {
      final SoundInstance sound;
      final Vec3 pos;
      final boolean disc;
      final long lastNanos;
      boolean confirmed;

      Source(SoundInstance sound, Vec3 pos, boolean disc, long lastNanos) {
         this.sound = sound;
         this.pos = pos;
         this.disc = disc;
         this.lastNanos = lastNanos;
      }
   }
}
