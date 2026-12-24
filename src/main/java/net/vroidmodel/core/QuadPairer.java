package net.vroidmodel.core;

import java.util.Arrays;
import java.util.HashMap;

public final class QuadPairer {
   private QuadPairer() {
   }

   public static int[] pair(int[] tris) {
      int nt = tris.length / 3;
      HashMap<Long, int[]> edges = new HashMap<>(nt * 4);

      for (int t = 0; t < nt; t++) {
         for (int e = 0; e < 3; e++) {
            int u = tris[t * 3 + e];
            int v = tris[t * 3 + (e + 1) % 3];
            int[] l = edges.get(key(u, v));
            if (l == null) {
               edges.put(key(u, v), new int[]{t});
            } else {
               l = Arrays.copyOf(l, l.length + 1);
               l[l.length - 1] = t;
               edges.put(key(u, v), l);
            }
         }
      }

      boolean[] used = new boolean[nt];
      int[] out = new int[nt * 4];
      int q = 0;

      for (int t = 0; t < nt; t++) {
         if (!used[t]) {
            int a = tris[t * 3];
            int b = tris[t * 3 + 1];
            int c = tris[t * 3 + 2];
            used[t] = true;
            int[] quad = null;
            int[] tv = new int[]{a, b, c};

            for (int e = 0; e < 3 && quad == null; e++) {
               int u = tv[e];
               int v = tv[(e + 1) % 3];
               int[] cands = edges.get(key(v, u));
               if (cands != null) {
                  for (int o : cands) {
                     if (!used[o]) {
                        quad = tryPair(a, b, c, tris[o * 3], tris[o * 3 + 1], tris[o * 3 + 2]);
                        if (quad != null) {
                           used[o] = true;
                           break;
                        }
                     }
                  }
               }
            }

            if (quad != null) {
               System.arraycopy(quad, 0, out, q, 4);
               q += 4;
            } else {
               out[q++] = a;
               out[q++] = b;
               out[q++] = c;
               out[q++] = c;
            }
         }
      }

      return Arrays.copyOf(out, q);
   }

   private static long key(int u, int v) {
      return (long)u << 32 | v & 4294967295L;
   }

   static int[] tryPair(int a, int b, int c, int d0, int d1, int d2) {
      int[] t1 = new int[]{a, b, c};
      int[] t2 = new int[]{d0, d1, d2};
      if (a != b && b != c && a != c && d0 != d1 && d1 != d2 && d0 != d2) {
         for (int i = 0; i < 3; i++) {
            int o = t1[i];
            int s1 = t1[(i + 1) % 3];
            int s2 = t1[(i + 2) % 3];

            for (int k = 0; k < 3; k++) {
               if (t2[k] == s2 && t2[(k + 1) % 3] == s1) {
                  int d = t2[(k + 2) % 3];
                  if (d == o) {
                     return null;
                  }

                  return new int[]{s2, o, s1, d};
               }
            }
         }

         return null;
      } else {
         return null;
      }
   }
}
