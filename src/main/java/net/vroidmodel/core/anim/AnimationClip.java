package net.vroidmodel.core.anim;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import net.vroidmodel.core.math.VMath;

public final class AnimationClip {
   public final String name;
   public final float fps;
   public final int frames;
   public final float rootSpeed;
   public final boolean loop;
   public final Map<String, float[]> tracks = new HashMap<>();
   public final float[] hips;

   private AnimationClip(String name, float fps, int frames, float rootSpeed, boolean loop, float[] hips) {
      this.name = name;
      this.fps = fps;
      this.frames = frames;
      this.rootSpeed = rootSpeed;
      this.loop = loop;
      this.hips = hips;
   }

   public static AnimationClip of(String name, float fps, int frames, float rootSpeed, boolean loop, Map<String, float[]> tracks, float[] hips) {
      AnimationClip c = new AnimationClip(name, fps, frames, rootSpeed, loop, hips);
      c.tracks.putAll(tracks);
      return c;
   }

   public float duration() {
      return this.frames > 1 ? (this.frames - 1) / this.fps : 0.0F;
   }

   public static AnimationClip read(String name, InputStream in) throws IOException {
      byte[] all = in.readAllBytes();
      ByteBuffer b = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
      if (all.length >= 21 && b.get(0) == 86 && b.get(1) == 65 && b.get(2) == 78 && b.get(3) == 77) {
         b.position(4);
         int version = b.getShort() & '\uffff';
         if (version != 1) {
            throw new IOException(name + ": unsupported .vanim version " + version);
         }

         float fps = b.getFloat();
         int frames = b.getInt();
         float speed = b.getFloat();
         boolean loop = b.get() != 0;
         int bones = b.getShort() & '\uffff';
         Map<String, float[]> tracks = new HashMap<>();

         for (int i = 0; i < bones; i++) {
            int len = b.get() & 255;
            byte[] nb = new byte[len];
            b.get(nb);
            float[] q = new float[frames * 4];

            for (int k = 0; k < q.length; k++) {
               q[k] = b.getFloat();
            }

            tracks.put(new String(nb, StandardCharsets.US_ASCII), q);
         }

         float[] hips = new float[frames * 3];

         for (int k = 0; k < hips.length; k++) {
            hips[k] = b.getFloat();
         }

         AnimationClip c = new AnimationClip(name, fps, frames, speed, loop, hips);
         c.tracks.putAll(tracks);
         return c;
      } else {
         throw new IOException(name + ": not a .vanim file");
      }
   }

   private float framePos(float t) {
      if (this.frames <= 1) {
         return 0.0F;
      }

      float d = this.duration();
      if (this.loop) {
         t %= d;
         if (t < 0.0F) {
            t += d;
         }
      } else {
         t = Math.max(0.0F, Math.min(d, t));
      }

      return t * this.fps;
   }

   public boolean sample(String bone, float t, float[] out) {
      float[] q = this.tracks.get(bone);
      if (q == null) {
         return false;
      }

      float fp = this.framePos(t);
      int a = Math.min(this.frames - 1, (int)fp);
      int b = this.loop ? (a + 1) % this.frames : Math.min(this.frames - 1, a + 1);
      float f = fp - a;
      float[] qa = new float[]{q[a * 4], q[a * 4 + 1], q[a * 4 + 2], q[a * 4 + 3]};
      float[] qb = new float[]{q[b * 4], q[b * 4 + 1], q[b * 4 + 2], q[b * 4 + 3]};
      VMath.qslerp(qa, qb, f, out);
      return true;
   }

   public void sampleHips(float t, float[] out) {
      float fp = this.framePos(t);
      int a = Math.min(this.frames - 1, (int)fp);
      int b = this.loop ? (a + 1) % this.frames : Math.min(this.frames - 1, a + 1);
      float f = fp - a;

      for (int i = 0; i < 3; i++) {
         out[i] = this.hips[a * 3 + i] + (this.hips[b * 3 + i] - this.hips[a * 3 + i]) * f;
      }
   }
}
