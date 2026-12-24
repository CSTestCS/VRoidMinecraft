package net.vroidmodel.core.anim;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

public final class FbxAnimationConverter {
   private static final Map<String, String> ALIASES = new HashMap<>();
   static final Map<String, String> MIXAMO_TO_VRM;
   private static final double KTIME = 4.6186158E10;
   private static final Object[][] SKEL;

   private FbxAnimationConverter() {
   }

   public static String clipName(String fileName) {
      String base = fileName;
      int dot = base.lastIndexOf(46);
      if (dot > 0) {
         base = base.substring(0, dot);
      }

      String key = base.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
      if (key.startsWith("generic") && key.length() > 7) {
         key = key.substring(7);
      }

      key = key.replaceAll("\\d+$", "");
      String known = ALIASES.get(key);
      if (known != null) {
         return known;
      }

      String s = base.replaceAll("[^A-Za-z0-9]", "");
      if (s.toLowerCase(Locale.ROOT).startsWith("generic") && s.length() > 7) {
         s = s.substring(7);
      }

      return s.isEmpty() ? base : Character.toLowerCase(s.charAt(0)) + s.substring(1);
   }

   public static boolean isKnownName(String clipName) {
      return ALIASES.containsValue(clipName);
   }

   static List<FbxAnimationConverter.Node> readFbx(byte[] data) throws IOException {
      String magic = "Kaydara FBX Binary";
      if (data.length >= 27 && new String(data, 0, magic.length(), StandardCharsets.US_ASCII).equals(magic)) {
         ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
         int version = b.getInt(23);
         boolean wide = version >= 7500;
         b.position(27);
         List<FbxAnimationConverter.Node> nodes = new ArrayList<>();

         while (b.remaining() > 13) {
            FbxAnimationConverter.Node n = readNode(b, wide);
            if (n == null) {
               break;
            }

            nodes.add(n);
         }

         return nodes;
      } else {
         throw new IOException("not a binary FBX (ASCII FBX is not supported - re-export as binary, e.g. the Mixamo default)");
      }
   }

   private static FbxAnimationConverter.Node readNode(ByteBuffer b, boolean wide) throws IOException {
      long end;
      long nprops;
      if (wide) {
         end = b.getLong();
         nprops = b.getLong();
         b.getLong();
      } else {
         end = b.getInt() & 4294967295L;
         nprops = b.getInt() & 4294967295L;
         b.getInt();
      }

      int nlen = b.get() & 255;
      if (end == 0L) {
         return null;
      }

      byte[] nb = new byte[nlen];
      b.get(nb);
      FbxAnimationConverter.Node n = new FbxAnimationConverter.Node();
      n.name = new String(nb, StandardCharsets.US_ASCII);

      for (long i = 0L; i < nprops; i++) {
         char t = (char)b.get();
         switch (t) {
            case 'C':
               n.props.add(b.get() != 0 ? 1.0 : 0.0);
               break;
            case 'D':
               n.props.add(b.getDouble());
               break;
            case 'E':
            case 'G':
            case 'H':
            case 'J':
            case 'K':
            case 'M':
            case 'N':
            case 'O':
            case 'P':
            case 'Q':
            case 'T':
            case 'U':
            case 'V':
            case 'W':
            case 'X':
            case 'Z':
            case '[':
            case '\\':
            case ']':
            case '^':
            case '_':
            case '`':
            case 'a':
            case 'c':
            case 'e':
            case 'g':
            case 'h':
            case 'j':
            case 'k':
            default:
               throw new IOException("bad FBX property type '" + t + "'");
            case 'F':
               n.props.add((double)b.getFloat());
               break;
            case 'I':
               n.props.add((double)b.getInt());
               break;
            case 'L':
               n.props.add(b.getLong());
               break;
            case 'R':
            case 'S': {
               int len = b.getInt();
               byte[] raw = new byte[len];
               b.get(raw);
               n.props.add(t == 'S' ? new String(raw, StandardCharsets.UTF_8) : raw);
               break;
            }
            case 'Y':
               n.props.add((double)b.getShort());
               break;
            case 'b':
            case 'd':
            case 'f':
            case 'i':
            case 'l': {
               int count = b.getInt();
               int enc = b.getInt();
               int clen = b.getInt();
               byte[] raw = new byte[clen];
               b.get(raw);
               if (enc == 1) {
                  raw = inflate(raw);
               }

               ByteBuffer rb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
               if (t == 'l') {
                  long[] a = new long[count];

                  for (int k = 0; k < count; k++) {
                     a[k] = rb.getLong();
                  }

                  n.props.add(a);
               } else {
                  double[] a = new double[count];

                  for (int k = 0; k < count; k++) {
                     a[k] = switch (t) {
                        case 'd' -> rb.getDouble();
                        case 'f' -> rb.getFloat();
                        case 'i' -> rb.getInt();
                        default -> rb.get();
                     };
                  }

                  n.props.add(a);
               }
            }
         }
      }

      while (b.position() < end) {
         FbxAnimationConverter.Node c = readNode(b, wide);
         if (c == null) {
            break;
         }

         n.children.add(c);
      }

      b.position((int)end);
      return n;
   }

   private static byte[] inflate(byte[] raw) throws IOException {
      Inflater inf = new Inflater();
      inf.setInput(raw);
      ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length * 4);
      byte[] buf = new byte[65536];

      try {
         while (!inf.finished()) {
            int k = inf.inflate(buf);
            if (k == 0 && (inf.needsInput() || inf.needsDictionary())) {
               break;
            }

            out.write(buf, 0, k);
         }
      } catch (DataFormatException e) {
         throw new IOException("corrupt compressed FBX data", e);
      } finally {
         inf.end();
      }

      return out.toByteArray();
   }

   private static Map<String, List<Object>> props70(FbxAnimationConverter.Node node) {
      Map<String, List<Object>> out = new HashMap<>();
      FbxAnimationConverter.Node p = node.child("Properties70");
      if (p != null) {
         for (FbxAnimationConverter.Node e : p.children) {
            if (e.name.equals("P") && !e.props.isEmpty()) {
               out.put((String)e.props.get(0), e.props.size() > 4 ? e.props.subList(4, e.props.size()) : List.of());
            }
         }
      }

      return out;
   }

   private static double[] vec3(Map<String, List<Object>> p, String key, double[] def) {
      List<Object> v = p.get(key);
      return v != null && v.size() >= 3 ? new double[]{num(v.get(0)), num(v.get(1)), num(v.get(2))} : def;
   }

   private static double num(Object o) {
      return o instanceof Number n ? n.doubleValue() : 0.0;
   }

   private static long id(Object o) {
      return o instanceof Long l ? l : (long)num(o);
   }

   static double[] qmul(double[] a, double[] b) {
      return new double[]{
         a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
         a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
         a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
         a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
      };
   }

   static double[] qinv(double[] q) {
      return new double[]{-q[0], -q[1], -q[2], q[3]};
   }

   static double[] qnorm(double[] q) {
      double l = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
      if (l == 0.0) {
         l = 1.0;
      }

      return new double[]{q[0] / l, q[1] / l, q[2] / l, q[3] / l};
   }

   static double[] qaxis(int axis, double deg) {
      double r = Math.toRadians(deg) / 2.0;
      double s = Math.sin(r);
      double[] q = new double[]{0.0, 0.0, 0.0, Math.cos(r)};
      q[axis] = s;
      return q;
   }

   static double[] euler(double[] e, int order) {
      double[] qx = qaxis(0, e[0]);
      double[] qy = qaxis(1, e[1]);
      double[] qz = qaxis(2, e[2]);

      double[][] seq = switch (order) {
         case 1 -> new double[][]{qx, qz, qy};
         case 2 -> new double[][]{qy, qz, qx};
         case 3 -> new double[][]{qy, qx, qz};
         case 4 -> new double[][]{qz, qx, qy};
         case 5 -> new double[][]{qz, qy, qx};
         default -> new double[][]{qx, qy, qz};
      };
      double[] q = new double[]{0.0, 0.0, 0.0, 1.0};

      for (double[] r : seq) {
         q = qmul(r, q);
      }

      return qnorm(q);
   }

   static double[] qrot(double[] q, double[] v) {
      double[] p = qmul(qmul(q, new double[]{v[0], v[1], v[2], 0.0}), qinv(q));
      return new double[]{p[0], p[1], p[2]};
   }

   public static AnimationClip convert(String clipName, byte[] data, boolean loop) throws IOException {
      float fps = 30.0F;
      List<FbxAnimationConverter.Node> nodes = readFbx(data);
      FbxAnimationConverter.Node objects = null;
      FbxAnimationConverter.Node conns = null;
      FbxAnimationConverter.Node gs = null;

      for (FbxAnimationConverter.Node n : nodes) {
         switch (n.name) {
            case "Objects":
               objects = n;
               break;
            case "Connections":
               conns = n;
               break;
            case "GlobalSettings":
               gs = n;
         }
      }

      if (objects != null && conns != null) {
         double unit = 1.0;
         if (gs != null) {
            List<Object> u = props70(gs).get("UnitScaleFactor");
            if (u != null && !u.isEmpty()) {
               unit = num(u.get(0));
            }
         }

         double toM = unit / 100.0;
         Map<Long, FbxAnimationConverter.Model> models = new HashMap<>();
         Map<Long, FbxAnimationConverter.CurveNode> curveNodes = new HashMap<>();
         Map<Long, FbxAnimationConverter.Curve> curves = new HashMap<>();

         for (FbxAnimationConverter.Node o : objects.children) {
            if (o.props.size() >= 2) {
               switch (o.name) {
                  case "Model":
                     FbxAnimationConverter.Model m = new FbxAnimationConverter.Model();
                     String full = ((String)o.props.get(1)).split("\u0000")[0];
                     m.name = full.substring(full.lastIndexOf(58) + 1);
                     Map<String, List<Object>> p = props70(o);
                     m.t = vec3(p, "Lcl Translation", new double[3]);
                     m.r = vec3(p, "Lcl Rotation", new double[3]);
                     m.pre = vec3(p, "PreRotation", new double[3]);
                     m.post = vec3(p, "PostRotation", new double[3]);
                     List<Object> ro = p.get("RotationOrder");
                     m.order = ro != null && !ro.isEmpty() ? (int)num(ro.get(0)) : 0;
                     models.put(id(o.props.get(0)), m);
                     break;
                  case "AnimationCurveNode":
                     FbxAnimationConverter.CurveNode cn = new FbxAnimationConverter.CurveNode();
                     cn.defaults = props70(o);
                     curveNodes.put(id(o.props.get(0)), cn);
                     break;
                  case "AnimationCurve":
                     FbxAnimationConverter.Node kt = o.child("KeyTime");
                     FbxAnimationConverter.Node kv = o.child("KeyValueFloat");
                     if (kt != null && kv != null && !kt.props.isEmpty() && !kv.props.isEmpty()) {
                        long[] times = kt.props.get(0) instanceof long[] l ? l : new long[0];
                        double[] vals = kv.props.get(0) instanceof double[] d ? d : new double[0];
                        curves.put(id(o.props.get(0)), new FbxAnimationConverter.Curve(times, vals));
                     }
               }
            }
         }

         for (FbxAnimationConverter.Node c : conns.children) {
            if (c.name.equals("C") && c.props.size() >= 3) {
               String kind = (String)c.props.get(0);
               long src = id(c.props.get(1));
               long dst = id(c.props.get(2));
               if (kind.equals("OO") && models.containsKey(src) && models.containsKey(dst)) {
                  models.get(src).parent = dst;
               } else if (kind.equals("OP") && c.props.size() > 3) {
                  String prop = (String)c.props.get(3);
                  if (curves.containsKey(src) && curveNodes.containsKey(dst)) {
                     curveNodes.get(dst).axes.put(prop, curves.get(src));
                  } else if (curveNodes.containsKey(src) && models.containsKey(dst)) {
                     curveNodes.get(src).model = dst;
                     curveNodes.get(src).prop = prop;
                  }
               }
            }
         }

         for (FbxAnimationConverter.CurveNode cn : curveNodes.values()) {
            if (cn.model != Long.MIN_VALUE) {
               models.get(cn.model).curves.put(cn.prop, cn);
            }
         }

         long tmin = Long.MAX_VALUE;
         long tmax = Long.MIN_VALUE;

         for (FbxAnimationConverter.CurveNode cn : curveNodes.values()) {
            if (cn.model != Long.MIN_VALUE) {
               for (FbxAnimationConverter.Curve cv : cn.axes.values()) {
                  if (cv.t.length != 0) {
                     tmin = Math.min(tmin, cv.t[0]);
                     tmax = Math.max(tmax, cv.t[cv.t.length - 1]);
                  }
               }
            }
         }

         if (tmin == Long.MAX_VALUE) {
            throw new IOException("FBX contains no animation curves");
         }

         double duration = (tmax - tmin) / 4.6186158E10;
         int frames = Math.max(1, (int)Math.round(duration * 30.0) + 1);
         long t0 = tmin;
         Map<String, Long> byName = new HashMap<>();

         for (Entry<Long, FbxAnimationConverter.Model> e : models.entrySet()) {
            byName.putIfAbsent(e.getValue().name, e.getKey());
         }

         Long hipsId = byName.get("Hips");
         if (hipsId == null) {
            throw new IOException("not a Mixamo rig (no mixamorig:Hips bone)");
         }

         FbxAnimationConverter.Model hm = models.get(hipsId);
         double[] hipsRest = worldPos(models, hipsId);
         double hipsHeight = hipsRest[1] * toM;
         if (hipsHeight < 0.1) {
            hipsHeight = 1.0;
         }

         Map<String, float[]> tracks = new LinkedHashMap<>();

         for (Entry<String, String> e : MIXAMO_TO_VRM.entrySet()) {
            Long mid = byName.get(e.getKey());
            if (mid != null) {
               FbxAnimationConverter.Model m = models.get(mid);
               double[] parentRest = models.containsKey(m.parent) ? restWorld(models, m.parent) : new double[]{0.0, 0.0, 0.0, 1.0};
               double[] restInv = qinv(restWorld(models, mid));
               float[] track = new float[frames * 4];
               double[] prev = null;

               for (int f = 0; f < frames; f++) {
                  double t = f / 30.0;
                  double[] q = localRot(m, animValues(m, "Lcl Rotation", m.r, t, t0));
                  q = qnorm(qmul(qmul(parentRest, q), restInv));
                  if (prev != null && prev[0] * q[0] + prev[1] * q[1] + prev[2] * q[2] + prev[3] * q[3] < 0.0) {
                     q = new double[]{-q[0], -q[1], -q[2], -q[3]};
                  }

                  for (int k = 0; k < 4; k++) {
                     track[f * 4 + k] = (float)q[k];
                  }

                  prev = q;
               }

               tracks.put(e.getValue(), track);
            }
         }

         if (tracks.containsKey("hips") && tracks.size() >= 10) {
            double[] parentRest = models.containsKey(hm.parent) ? restWorld(models, hm.parent) : new double[]{0.0, 0.0, 0.0, 1.0};
            double[][] raw = new double[frames][];

            for (int f = 0; f < frames; f++) {
               double[] lt = animValues(hm, "Lcl Translation", hm.t, f / 30.0, t0);
               double[] v = qrot(parentRest, lt);
               raw[f] = new double[]{(v[0] - hipsRest[0]) * toM, (v[1] - hipsRest[1]) * toM, (v[2] - hipsRest[2]) * toM};
            }

            double dx = raw[frames - 1][0] - raw[0][0];
            double dz = raw[frames - 1][2] - raw[0][2];
            double speed = Math.sqrt(dx * dx + dz * dz) / Math.max(duration, 1.0E-6) / hipsHeight;
            float[] hips = new float[frames * 3];

            for (int f = 0; f < frames; f++) {
               double k = (double)f / Math.max(frames - 1, 1);
               hips[f * 3] = (float)((raw[f][0] - (raw[0][0] + dx * k)) / hipsHeight);
               hips[f * 3 + 1] = (float)(raw[f][1] / hipsHeight);
               hips[f * 3 + 2] = (float)((raw[f][2] - (raw[0][2] + dz * k)) / hipsHeight);
            }

            AnimationClip clip = AnimationClip.of(clipName, 30.0F, frames, (float)speed, loop, tracks, hips);
            float footSpeed = footSpeed(clip) / 0.95F;
            if (footSpeed > 0.05F) {
               clip = AnimationClip.of(clipName, 30.0F, frames, footSpeed, loop, tracks, hips);
            }

            return clip;
         } else {
            throw new IOException("too few Mixamo bones found (" + tracks.size() + ")");
         }
      } else {
         throw new IOException("FBX has no objects/connections");
      }
   }

   private static double[] localRot(FbxAnimationConverter.Model m, double[] eul) {
      double[] q = euler(eul, m.order);
      return qnorm(qmul(qmul(euler(m.pre, 0), q), qinv(euler(m.post, 0))));
   }

   private static double[] restWorld(Map<Long, FbxAnimationConverter.Model> models, long id) {
      FbxAnimationConverter.Model m = models.get(id);
      if (m.restWorld != null) {
         return m.restWorld;
      }

      double[] q = localRot(m, m.r);
      if (models.containsKey(m.parent) && m.parent != id) {
         q = qmul(restWorld(models, m.parent), q);
      }

      m.restWorld = q;
      return q;
   }

   private static double[] worldPos(Map<Long, FbxAnimationConverter.Model> models, long id) {
      FbxAnimationConverter.Model m = models.get(id);
      if (models.containsKey(m.parent) && m.parent != id) {
         double[] pp = worldPos(models, m.parent);
         double[] v = qrot(restWorld(models, m.parent), m.t);
         return new double[]{pp[0] + v[0], pp[1] + v[1], pp[2] + v[2]};
      } else {
         return (double[])m.t.clone();
      }
   }

   private static double[] animValues(FbxAnimationConverter.Model m, String prop, double[] def, double t, long t0) {
      FbxAnimationConverter.CurveNode cn = m.curves.get(prop);
      if (cn == null) {
         return def;
      }

      double[] out = new double[3];
      String[] ax = new String[]{"d|X", "d|Y", "d|Z"};

      for (int i = 0; i < 3; i++) {
         List<Object> d = cn.defaults.get(ax[i]);
         double dv = d != null && !d.isEmpty() ? num(d.get(0)) : def[i];
         out[i] = sample(cn.axes.get(ax[i]), t, dv, t0);
      }

      return out;
   }

   private static double sample(FbxAnimationConverter.Curve c, double t, double def, long t0) {
      if (c != null && c.t.length != 0 && c.v.length >= c.t.length) {
         double tt = t0 + t * 4.6186158E10;
         if (tt <= c.t[0]) {
            return c.v[0];
         }

         int n = c.t.length;
         if (tt >= c.t[n - 1]) {
            return c.v[n - 1];
         }

         int lo = 0;
         int hi = n - 1;

         while (hi - lo > 1) {
            int mid = lo + hi >>> 1;
            if (c.t[mid] <= tt) {
               lo = mid;
            } else {
               hi = mid;
            }
         }

         double f = (tt - c.t[lo]) / (c.t[hi] - c.t[lo]);
         return c.v[lo] + (c.v[hi] - c.v[lo]) * f;
      } else {
         return def;
      }
   }

   static float footSpeed(AnimationClip c) {
      int F = c.frames;
      double[][][] feet = new double[2][F][];

      for (int f = 0; f < F; f++) {
         Map<String, double[]> wq = new HashMap<>();
         Map<String, double[]> wp = new HashMap<>();

         for (Object[] s : SKEL) {
            String name = (String)s[0];
            String parent = (String)s[1];
            double[] off = (double[])s[2];
            float[] tr = c.tracks.get(name);
            double[] q = tr != null ? new double[]{tr[f * 4], tr[f * 4 + 1], tr[f * 4 + 2], tr[f * 4 + 3]} : new double[]{0.0, 0.0, 0.0, 1.0};
            if (parent == null) {
               wp.put(name, new double[]{off[0] + c.hips[f * 3] * 0.95, off[1] + c.hips[f * 3 + 1] * 0.95, off[2] + c.hips[f * 3 + 2] * 0.95});
               wq.put(name, q);
            } else {
               double[] v = qrot(wq.get(parent), off);
               double[] pp = wp.get(parent);
               wp.put(name, new double[]{pp[0] + v[0], pp[1] + v[1], pp[2] + v[2]});
               wq.put(name, qmul(wq.get(parent), q));
            }
         }

         feet[0][f] = wp.get("leftFoot");
         feet[1][f] = wp.get("rightFoot");
      }

      double tot = 0.0;
      int cnt = 0;

      for (double[][] ps : feet) {
         double ymin = Double.MAX_VALUE;

         for (double[] p : ps) {
            ymin = Math.min(ymin, p[1]);
         }

         for (int f = 0; f + 1 < F; f++) {
            if (ps[f][1] < ymin + 0.03 && ps[f + 1][1] < ymin + 0.03) {
               tot += Math.hypot(ps[f + 1][0] - ps[f][0], ps[f + 1][2] - ps[f][2]);
               cnt++;
            }
         }
      }

      return cnt > 0 ? (float)(tot / cnt * c.fps) : 0.0F;
   }

   static {
      for (String n : AnimationLibrary.BUILTIN) {
         ALIASES.put(n.toLowerCase(Locale.ROOT), n);
      }

      String[][] extra = new String[][]{
         {"walking", "walk"},
         {"running", "run"},
         {"sprint", "run"},
         {"sprinting", "run"},
         {"walkback", "walkBackwards"},
         {"walkbackward", "walkBackwards"},
         {"walkingbackwards", "walkBackwards"},
         {"walkingbackward", "walkBackwards"},
         {"backwards", "walkBackwards"},
         {"leftstrafe", "walkLeft"},
         {"leftstrafewalking", "walkLeft"},
         {"leftstrafewalk", "walkLeft"},
         {"strafeleft", "walkLeft"},
         {"walkingleft", "walkLeft"},
         {"rightstrafe", "walkRight"},
         {"rightstrafewalking", "walkRight"},
         {"rightstrafewalk", "walkRight"},
         {"straferight", "walkRight"},
         {"walkingright", "walkRight"},
         {"crouchidle", "sneakIdle"},
         {"crouchingidle", "sneakIdle"},
         {"sneak", "sneakIdle"},
         {"sneaking", "sneakIdle"},
         {"crouchwalk", "sneakForward"},
         {"crouchedwalking", "sneakForward"},
         {"crouchwalking", "sneakForward"},
         {"sneakwalk", "sneakForward"},
         {"sneakwalking", "sneakForward"},
         {"swimming", "swim"},
         {"fly", "flying"},
         {"sitting", "sit"},
         {"sittingidle", "sit"},
         {"ride", "rideMob"},
         {"riding", "rideMob"},
         {"ridehorse", "rideMob"},
         {"horseriding", "rideMob"},
         {"swordslash", "swordAttack"},
         {"attack", "swordAttack"},
         {"slash", "swordAttack"},
         {"blocking", "block"},
         {"shieldblock", "block"},
         {"swordandshieldblock", "block"},
         {"jump", "jump"},
         {"jumping", "jump"},
         {"jumpup", "jump"},
         {"standingjump", "jump"},
         {"runningjump", "jump"},
         {"standingidle", "idle"},
         {"breathingidle", "idle"},
         {"happyidle", "idle"}
      };

      for (String[] e : extra) {
         ALIASES.put(e[0], e[1]);
      }

      MIXAMO_TO_VRM = new LinkedHashMap<>();
      extra = new String[][]{
         {"Hips", "hips"},
         {"Spine", "spine"},
         {"Spine1", "chest"},
         {"Spine2", "upperChest"},
         {"Neck", "neck"},
         {"Head", "head"},
         {"LeftShoulder", "leftShoulder"},
         {"LeftArm", "leftUpperArm"},
         {"LeftForeArm", "leftLowerArm"},
         {"LeftHand", "leftHand"},
         {"RightShoulder", "rightShoulder"},
         {"RightArm", "rightUpperArm"},
         {"RightForeArm", "rightLowerArm"},
         {"RightHand", "rightHand"},
         {"LeftUpLeg", "leftUpperLeg"},
         {"LeftLeg", "leftLowerLeg"},
         {"LeftFoot", "leftFoot"},
         {"LeftToeBase", "leftToes"},
         {"RightUpLeg", "rightUpperLeg"},
         {"RightLeg", "rightLowerLeg"},
         {"RightFoot", "rightFoot"},
         {"RightToeBase", "rightToes"}
      };

      for (String[] e : extra) {
         MIXAMO_TO_VRM.put(e[0], e[1]);
      }

      String[][] fingers = new String[][]{{"Thumb", "Thumb"}, {"Index", "Index"}, {"Middle", "Middle"}, {"Ring", "Ring"}, {"Pinky", "Little"}};

      for (String[] side : new String[][]{{"Left", "left"}, {"Right", "right"}}) {
         for (String[] f : fingers) {
            String[] names = f[0].equals("Thumb") ? new String[]{"Metacarpal", "Proximal", "Distal"} : new String[]{"Proximal", "Intermediate", "Distal"};

            for (int i = 0; i < 3; i++) {
               MIXAMO_TO_VRM.put(side[0] + "Hand" + f[0] + (i + 1), side[1] + f[1] + names[i]);
            }
         }
      }

      SKEL = new Object[][]{
         {"hips", null, new double[]{0.0, 0.95, 0.0}},
         {"leftUpperLeg", "hips", new double[]{0.09, -0.06, 0.0}},
         {"leftLowerLeg", "leftUpperLeg", new double[]{0.0, -0.42, 0.0}},
         {"leftFoot", "leftLowerLeg", new double[]{0.0, -0.4, 0.0}},
         {"rightUpperLeg", "hips", new double[]{-0.09, -0.06, 0.0}},
         {"rightLowerLeg", "rightUpperLeg", new double[]{0.0, -0.42, 0.0}},
         {"rightFoot", "rightLowerLeg", new double[]{0.0, -0.4, 0.0}}
      };
   }

   private record Curve(long[] t, double[] v) {
   }

   private static final class CurveNode {
      Map<String, List<Object>> defaults;
      final Map<String, FbxAnimationConverter.Curve> axes = new HashMap<>();
      long model = Long.MIN_VALUE;
      String prop;
   }

   private static final class Model {
      String name;
      double[] t;
      double[] r;
      double[] pre;
      double[] post;
      int order;
      long parent = Long.MIN_VALUE;
      final Map<String, FbxAnimationConverter.CurveNode> curves = new HashMap<>();
      double[] restWorld;
   }

   static final class Node {
      String name;
      final List<Object> props = new ArrayList<>();
      final List<FbxAnimationConverter.Node> children = new ArrayList<>();

      FbxAnimationConverter.Node child(String n) {
         for (FbxAnimationConverter.Node c : this.children) {
            if (c.name.equals(n)) {
               return c;
            }
         }

         return null;
      }
   }
}
