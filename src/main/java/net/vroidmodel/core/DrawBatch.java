package net.vroidmodel.core;

import java.util.Arrays;
import net.vroidmodel.core.gltf.GltfModel;
import net.vroidmodel.core.item.ArmorModel;
import net.vroidmodel.core.item.ArmorSkin;
import net.vroidmodel.core.item.PaletteMap;

public final class DrawBatch {
   public final TexturedModel owner;
   public final GltfModel.Primitive prim;
   public final int[] jointBones;
   public final float[] inverseBind;
   public final int meshIndex;
   public final String meshName;
   public final String nodeName;
   public final String materialName;
   public final float[] color;
   public final boolean translucent;
   public final boolean fromItem;
   public final float[] morphWeights;
   public final float[] baseMorphWeights;
   public boolean hidden;
   public final float[] outPos;
   public final float[] outNrm;
   final float[] jointMats;
   public String palette;
   public int bodyTint = -1;
   public int trim = -1;
   public ArmorSkin skin;
   private boolean baked;
   private boolean painted;
   public float opacity = 1.0F;
   public boolean doubleSided = true;
   public float[] viewPos;
   public float[] viewNrm;
   public int skinStamp;
   public final float[] viewM = new float[16];
   public int viewStamp = -1;
   public int[] shineCol;
   public float[] shineUv;
   /** The metal look is a wet film instead: only highlights, no mirrored surroundings. */
   public boolean wetShine;
   private int[] shineQuads;
   float[] morphPos;
   float[] morphNrm;
   public int dye = -1;
   public float glow;
   public int metal = -1;
   public float metalStrength = 1.0F;

   public DrawBatch(
      TexturedModel owner,
      GltfModel.Primitive prim,
      int[] jointBones,
      float[] inverseBind,
      int meshIndex,
      String meshName,
      String nodeName,
      String materialName,
      float[] color,
      boolean translucent,
      boolean fromItem,
      float[] morphWeights
   ) {
      this.owner = owner;
      this.prim = prim;
      this.jointBones = jointBones;
      this.inverseBind = inverseBind;
      this.meshIndex = meshIndex;
      this.meshName = meshName;
      this.nodeName = nodeName;
      this.materialName = materialName;
      this.color = color;
      this.translucent = translucent;
      this.fromItem = fromItem;
      this.baseMorphWeights = (float[])morphWeights.clone();
      this.morphWeights = morphWeights;
      this.outPos = new float[prim.vertexCount * 3];
      this.outNrm = new float[prim.vertexCount * 3];
      this.jointMats = new float[jointBones.length * 16];
   }

   public int schemeTint() {
      PaletteMap.Source src = PaletteMap.source;
      return this.palette != null && src != null && !PaletteMap.recolor ? src.tint(this.palette) : -1;
   }

   public Object texture() {
      this.baked = false;
      this.painted = false;
      PaletteMap.Source src = PaletteMap.source;
      boolean recolor = this.palette != null && PaletteMap.recolor;
      boolean pending = false;
      if (this.skin != null && src != null) {
         boolean gray = this.palette == null && this.dye != -1 && this.owner instanceof ArmorModel a && a.dyeGrayscale;
         int mul = this.palette != null ? src.tint(this.palette) : -1;
         Object t = src.skinned(this.owner, this.prim.material, this.skin, gray, mul != -1 ? mul : this.dye, recolor ? this.palette : null);
         if (t == PaletteMap.Source.PENDING) {
            pending = true;
         } else if (t != null) {
            this.baked = true;
            this.painted = this.skin.paint();
            return t;
         }
      }

      if (this.trim != -1 && src != null && !recolor && !pending) {
         boolean gray = this.palette == null && this.dye != -1 && this.owner instanceof ArmorModel a && a.dyeGrayscale;
         int mul = this.palette != null ? this.schemeTint() : -1;
         if (mul == -1) {
            mul = this.dye;
         }

         Object t = src.baked(this.owner, this.prim.material, gray, mul, this.trim);
         if (t != null) {
            this.baked = true;
            return t;
         }
      }

      if (recolor && src != null) {
         Object t = src.texture(this.owner, this.prim.material, this.palette);
         if (t != null) {
            return t;
         }
      }

      if (this.palette == null && this.dye != -1 && this.owner instanceof ArmorModel a && a.dyeGrayscale) {
         Object g = a.grayTextureForMaterial(this.prim.material);
         if (g != null) {
            return g;
         }
      }

      return this.owner.textureForMaterial(this.prim.material);
   }

   public boolean drawTranslucent() {
      return this.translucent || this.opacity < 0.999F;
   }

   public int[] quads() {
      int[] q = this.prim.quads;
      if (q == null) {
         this.prim.quads = q = QuadPairer.pair(this.prim.indices);
      }

      return q;
   }

   /** The quads to draw reflections on: all but the ones the texture cuts away, such as the gaps in lace. */
   public int[] shineQuads() {
      int img = this.owner.imageForMaterial(this.prim.material);
      GltfModel.Coverage c = img < 0 ? null : this.owner.gltf().images.get(img).coverage;
      if (c == null) {
         return this.quads();
      }

      if (this.shineQuads == null) {
         int[] q = this.quads();
         int[] out = new int[q.length];
         int n = 0;
         float[] uv = this.prim.uvs;

         for (int i = 0; i + 3 < q.length; i += 4) {
            float mu = 0.0F;
            float mv = 0.0F;

            for (int k = i; k < i + 4; k++) {
               mu += uv[q[k] * 2] / 4.0F;
               mv += uv[q[k] * 2 + 1] / 4.0F;
            }

            int solid = c.solid(mu, mv) ? 2 : 0;

            for (int k = i; k < i + 4; k++) {
               solid += c.solid((mu + uv[q[k] * 2]) / 2.0F, (mv + uv[q[k] * 2 + 1]) / 2.0F) ? 1 : 0;
            }

            if (solid >= 3) {
               System.arraycopy(q, i, out, n, 4);
               n += 4;
            }
         }

         this.shineQuads = Arrays.copyOf(out, n);
      }

      return this.shineQuads;
   }

   public int glowLight(int packed) {
      if (this.glow <= 0.0F) {
         return packed;
      }

      int g = Math.round(15.0F * Math.min(1.0F, this.glow));
      int block = Math.max(packed >>> 4 & 15, g);
      int sky = Math.max(packed >>> 20 & 15, g);
      return block << 4 | sky << 20;
   }

   public int argb() {
      float cr = this.color[0];
      float cg = this.color[1];
      float cb = this.color[2];
      if (this.painted && this.owner instanceof ArmorModel item) {
         // The armor brings its own colours; the material's would tint them.
         cr = item.tint[0];
         cg = item.tint[1];
         cb = item.tint[2];
      }

      if (this.metal != -1 && !this.wetShine) {
         float k = 1.0F - 0.06F * Math.min(1.5F, this.metalStrength);
         cr *= k;
         cg *= k;
         cb *= k;
      }

      if (this.bodyTint != -1 && !this.fromItem) {
         cr *= (this.bodyTint >> 16 & 0xFF) / 255.0F;
         cg *= (this.bodyTint >> 8 & 0xFF) / 255.0F;
         cb *= (this.bodyTint & 0xFF) / 255.0F;
      }

      if (this.trim != -1
         && !this.baked
         && this.owner instanceof ArmorModel am
         && this.prim.material >= 0
         && this.prim.material < am.gltf.materials.size()
         && am.gltf.materials.get(this.prim.material).baseColorTexture < 0
         && this.prim.material == am.trimFallbackMaterial()) {
         float l = Math.max(0.45F, Math.min(1.1F, (0.299F * cr + 0.587F * cg + 0.114F * cb) * 1.25F));
         cr = (this.trim >> 16 & 0xFF) / 255.0F * l;
         cg = (this.trim >> 8 & 0xFF) / 255.0F * l;
         cb = (this.trim & 0xFF) / 255.0F * l;
      }

      if (!this.baked) {
         int t = this.palette != null ? this.schemeTint() : -1;
         if (t == -1) {
            t = this.dye;
         }

         if (t != -1) {
            cr *= (t >> 16 & 0xFF) / 255.0F;
            cg *= (t >> 8 & 0xFF) / 255.0F;
            cb *= (t & 0xFF) / 255.0F;
         }
      }

      int a = clamp(this.color[3] * this.opacity);
      int r = clamp(cr);
      int g = clamp(cg);
      int b = clamp(cb);
      return a << 24 | r << 16 | g << 8 | b;
   }

   private static int clamp(float f) {
      return Math.max(0, Math.min(255, Math.round(f * 255.0F)));
   }
}
