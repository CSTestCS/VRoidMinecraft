package net.vroidmodel.core.math;

import java.util.Arrays;

public final class VMath {
   public static final float[] QUAT_IDENTITY = new float[]{0.0F, 0.0F, 0.0F, 1.0F};

   private VMath() {
   }

   public static float[] quat(float x, float y, float z, float w) {
      return new float[]{x, y, z, w};
   }

   public static float[] qmul(float[] a, float[] b, float[] out) {
      float x = a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1];
      float y = a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0];
      float z = a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3];
      float w = a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2];
      out[0] = x;
      out[1] = y;
      out[2] = z;
      out[3] = w;
      return out;
   }

   public static float[] qconj(float[] q, float[] out) {
      out[0] = -q[0];
      out[1] = -q[1];
      out[2] = -q[2];
      out[3] = q[3];
      return out;
   }

   public static float[] qnormalize(float[] q) {
      float l = (float)Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
      if (l < 1.0E-8F) {
         q[0] = 0.0F;
         q[1] = 0.0F;
         q[2] = 0.0F;
         q[3] = 1.0F;
         return q;
      } else {
         q[0] /= l;
         q[1] /= l;
         q[2] /= l;
         q[3] /= l;
         return q;
      }
   }

   public static float[] qaxisAngle(float ax, float ay, float az, float rad) {
      float s = (float)Math.sin(rad * 0.5);
      float c = (float)Math.cos(rad * 0.5);
      float l = (float)Math.sqrt(ax * ax + ay * ay + az * az);
      return l < 1.0E-8F ? new float[]{0.0F, 0.0F, 0.0F, 1.0F} : new float[]{ax / l * s, ay / l * s, az / l * s, c};
   }

   public static float[] qrotX(float rad) {
      return qaxisAngle(1.0F, 0.0F, 0.0F, rad);
   }

   public static float[] qrotY(float rad) {
      return qaxisAngle(0.0F, 1.0F, 0.0F, rad);
   }

   public static float[] qrotZ(float rad) {
      return qaxisAngle(0.0F, 0.0F, 1.0F, rad);
   }

   public static float[] qeulerDeg(float x, float y, float z) {
      float[] qx = qrotX((float)Math.toRadians(x));
      float[] qy = qrotY((float)Math.toRadians(y));
      float[] qz = qrotZ((float)Math.toRadians(z));
      float[] t = qmul(qy, qx, new float[4]);
      return qmul(qz, t, t);
   }

   public static float[] qrotate(float[] q, float[] v, float[] out) {
      float qx = q[0];
      float qy = q[1];
      float qz = q[2];
      float qw = q[3];
      float vx = v[0];
      float vy = v[1];
      float vz = v[2];
      float tx = 2.0F * (qy * vz - qz * vy);
      float ty = 2.0F * (qz * vx - qx * vz);
      float tz = 2.0F * (qx * vy - qy * vx);
      out[0] = vx + qw * tx + (qy * tz - qz * ty);
      out[1] = vy + qw * ty + (qz * tx - qx * tz);
      out[2] = vz + qw * tz + (qx * ty - qy * tx);
      return out;
   }

   public static float[] qfromTo(float[] a, float[] b, float[] out) {
      float d = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
      if (d < -0.999999F) {
         float ax = 0.0F;
         float ay = -a[2];
         float az = a[1];
         if (ay * ay + az * az < 1.0E-6F) {
            ax = a[2];
            ay = 0.0F;
            az = -a[0];
         }

         float[] r = qaxisAngle(ax, ay, az, (float) Math.PI);
         System.arraycopy(r, 0, out, 0, 4);
         return out;
      } else {
         out[0] = a[1] * b[2] - a[2] * b[1];
         out[1] = a[2] * b[0] - a[0] * b[2];
         out[2] = a[0] * b[1] - a[1] * b[0];
         out[3] = 1.0F + d;
         return qnormalize(out);
      }
   }

   public static float[] qslerp(float[] a, float[] b, float t, float[] out) {
      float bx = b[0];
      float by = b[1];
      float bz = b[2];
      float bw = b[3];
      float cos = a[0] * bx + a[1] * by + a[2] * bz + a[3] * bw;
      if (cos < 0.0F) {
         cos = -cos;
         bx = -bx;
         by = -by;
         bz = -bz;
         bw = -bw;
      }

      float k0;
      float k1;
      if (cos > 0.9995F) {
         k0 = 1.0F - t;
         k1 = t;
      } else {
         float ang = (float)Math.acos(cos);
         float sin = (float)Math.sin(ang);
         k0 = (float)Math.sin((1.0F - t) * ang) / sin;
         k1 = (float)Math.sin(t * ang) / sin;
      }

      out[0] = a[0] * k0 + bx * k1;
      out[1] = a[1] * k0 + by * k1;
      out[2] = a[2] * k0 + bz * k1;
      out[3] = a[3] * k0 + bw * k1;
      return qnormalize(out);
   }

   public static float len(float[] v) {
      return (float)Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
   }

   public static float[] normalize(float[] v) {
      float l = len(v);
      if (l > 1.0E-8F) {
         v[0] /= l;
         v[1] /= l;
         v[2] /= l;
      }

      return v;
   }

   public static float dist(float[] a, float[] b) {
      float dx = a[0] - b[0];
      float dy = a[1] - b[1];
      float dz = a[2] - b[2];
      return (float)Math.sqrt(dx * dx + dy * dy + dz * dz);
   }

   public static float[] identity() {
      float[] m = new float[16];
      m[0] = m[5] = m[10] = m[15] = 1.0F;
      return m;
   }

   public static float[] setIdentity(float[] m) {
      Arrays.fill(m, 0.0F);
      m[0] = m[5] = m[10] = m[15] = 1.0F;
      return m;
   }

   public static float[] mul(float[] a, float[] b, float[] out) {
      for (int c = 0; c < 4; c++) {
         for (int r = 0; r < 4; r++) {
            out[c * 4 + r] = a[r] * b[c * 4] + a[4 + r] * b[c * 4 + 1] + a[8 + r] * b[c * 4 + 2] + a[12 + r] * b[c * 4 + 3];
         }
      }

      return out;
   }

   public static float[] trs(float[] t, float[] q, float[] s, float[] out) {
      float x = q[0];
      float y = q[1];
      float z = q[2];
      float w = q[3];
      float x2 = x + x;
      float y2 = y + y;
      float z2 = z + z;
      float xx = x * x2;
      float xy = x * y2;
      float xz = x * z2;
      float yy = y * y2;
      float yz = y * z2;
      float zz = z * z2;
      float wx = w * x2;
      float wy = w * y2;
      float wz = w * z2;
      out[0] = (1.0F - (yy + zz)) * s[0];
      out[1] = (xy + wz) * s[0];
      out[2] = (xz - wy) * s[0];
      out[3] = 0.0F;
      out[4] = (xy - wz) * s[1];
      out[5] = (1.0F - (xx + zz)) * s[1];
      out[6] = (yz + wx) * s[1];
      out[7] = 0.0F;
      out[8] = (xz + wy) * s[2];
      out[9] = (yz - wx) * s[2];
      out[10] = (1.0F - (xx + yy)) * s[2];
      out[11] = 0.0F;
      out[12] = t[0];
      out[13] = t[1];
      out[14] = t[2];
      out[15] = 1.0F;
      return out;
   }

   public static float[] transformPoint(float[] m, float[] p, float[] out) {
      float x = p[0];
      float y = p[1];
      float z = p[2];
      out[0] = m[0] * x + m[4] * y + m[8] * z + m[12];
      out[1] = m[1] * x + m[5] * y + m[9] * z + m[13];
      out[2] = m[2] * x + m[6] * y + m[10] * z + m[14];
      return out;
   }

   public static float[] transformDir(float[] m, float[] p, float[] out) {
      float x = p[0];
      float y = p[1];
      float z = p[2];
      out[0] = m[0] * x + m[4] * y + m[8] * z;
      out[1] = m[1] * x + m[5] * y + m[9] * z;
      out[2] = m[2] * x + m[6] * y + m[10] * z;
      return out;
   }

   public static float[] translation(float[] m, float[] out) {
      out[0] = m[12];
      out[1] = m[13];
      out[2] = m[14];
      return out;
   }

   public static void decompose(float[] m, float[] t, float[] q, float[] s) {
      t[0] = m[12];
      t[1] = m[13];
      t[2] = m[14];
      float sx = (float)Math.sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]);
      float sy = (float)Math.sqrt(m[4] * m[4] + m[5] * m[5] + m[6] * m[6]);
      float sz = (float)Math.sqrt(m[8] * m[8] + m[9] * m[9] + m[10] * m[10]);
      s[0] = sx;
      s[1] = sy;
      s[2] = sz;
      float r00 = m[0] / sx;
      float r10 = m[1] / sx;
      float r20 = m[2] / sx;
      float r01 = m[4] / sy;
      float r11 = m[5] / sy;
      float r21 = m[6] / sy;
      float r02 = m[8] / sz;
      float r12 = m[9] / sz;
      float r22 = m[10] / sz;
      float tr = r00 + r11 + r22;
      if (tr > 0.0F) {
         float S = (float)Math.sqrt(tr + 1.0) * 2.0F;
         q[3] = 0.25F * S;
         q[0] = (r21 - r12) / S;
         q[1] = (r02 - r20) / S;
         q[2] = (r10 - r01) / S;
      } else if (r00 > r11 && r00 > r22) {
         float S = (float)Math.sqrt(1.0 + r00 - r11 - r22) * 2.0F;
         q[3] = (r21 - r12) / S;
         q[0] = 0.25F * S;
         q[1] = (r01 + r10) / S;
         q[2] = (r02 + r20) / S;
      } else if (r11 > r22) {
         float S = (float)Math.sqrt(1.0 + r11 - r00 - r22) * 2.0F;
         q[3] = (r02 - r20) / S;
         q[0] = (r01 + r10) / S;
         q[1] = 0.25F * S;
         q[2] = (r12 + r21) / S;
      } else {
         float S = (float)Math.sqrt(1.0 + r22 - r00 - r11) * 2.0F;
         q[3] = (r10 - r01) / S;
         q[0] = (r02 + r20) / S;
         q[1] = (r12 + r21) / S;
         q[2] = 0.25F * S;
      }

      qnormalize(q);
   }

   public static boolean invert(float[] m, float[] out) {
      float[] inv = new float[16];
      inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15] + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10];
      inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15] - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10];
      inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15] + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9];
      inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14] - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9];
      inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15] - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10];
      inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15] + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10];
      inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15] - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9];
      inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14] + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9];
      inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15] + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6];
      inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15] - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6];
      inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15] + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5];
      inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14] - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5];
      inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11] - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6];
      inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11] + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6];
      inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11] - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5];
      inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10] + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5];
      float det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12];
      if (Math.abs(det) < 1.0E-12F) {
         return false;
      }

      det = 1.0F / det;

      for (int i = 0; i < 16; i++) {
         out[i] = inv[i] * det;
      }

      return true;
   }
}
