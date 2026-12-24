package net.vroidmodel.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.SheepRenderState;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.EquipmentAssetManager;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.client.resources.model.EquipmentClientInfo.Layer;
import net.minecraft.client.resources.model.EquipmentClientInfo.LayerType;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.LivingEntity.SwingDescription;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterial;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.vroidmodel.client.compat.RunicSurvivalCompat;
import net.vroidmodel.client.social.MobEmotes;
import net.vroidmodel.client.social.SocialEngine;
import net.vroidmodel.client.social.SpeechBubbles;
import net.vroidmodel.config.ModConfig;
import net.vroidmodel.core.AvatarManager;
import net.vroidmodel.core.AvatarPack;
import net.vroidmodel.core.AvatarRuntime;
import net.vroidmodel.core.DrawBatch;
import net.vroidmodel.core.ReflectionMap;
import net.vroidmodel.core.anim.EmoteSet;
import net.vroidmodel.core.anim.ExpressionPicker;
import net.vroidmodel.core.anim.PoseInput;
import net.vroidmodel.mixin.EquipmentAssetsAccessor;
import org.joml.Matrix4f;

public final class VrmRenderBridge {
   private static final EquipmentSlot[] SLOTS = new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
   private static final String[] SLOT_NAMES = new String[]{"head", "chest", "legs", "feet"};
   private static final String[] PIECES = new String[]{"helmet", "chestplate", "leggings", "boots"};
   private static final Map<String, Integer> TRIM_COLORS = Map.ofEntries(
      Map.entry("amethyst", 10116294),
      Map.entry("copper", 11823181),
      Map.entry("diamond", 7269586),
      Map.entry("emerald", 1155126),
      Map.entry("gold", 14594349),
      Map.entry("iron", 15527148),
      Map.entry("lapis", 4288151),
      Map.entry("netherite", 6445145),
      Map.entry("quartz", 14931140),
      Map.entry("redstone", 9901575),
      Map.entry("resin", 16545810)
   );
   private static final Map<AvatarRuntime, float[]> GROUND = Collections.synchronizedMap(new WeakHashMap<>());
   public static final Map<UUID, List<AvatarManager.Worn>> LAST_WORN = new ConcurrentHashMap<>();
   private static final Map<AvatarRuntime, long[]> TIMES = Collections.synchronizedMap(new WeakHashMap<>());
   private static final Map<AvatarRuntime, float[]> LAST_ROOT = Collections.synchronizedMap(new WeakHashMap<>());
   private static final float[] PM = new float[16];
   private static final float[] NM = new float[9];
   private static final float[] M = new float[16];
   private static final float[] NR = new float[9];

   private VrmRenderBridge() {
   }

   public static void extract(LivingEntity e, LivingEntityRenderState state, float pt) {
      extract(e, (EntityRenderState)state, pt);
   }

   public static void extract(LivingEntity e, EntityRenderState state, float pt) {
      VrmStateAccess acc = (VrmStateAccess)state;
      Minecraft mc = Minecraft.getInstance();
      AvatarManager mgr = VRoidModelClient.manager();
      if (mgr != null && mc.player != null) {
         mgr.setSelf(mc.player.getUUID());
      }

      if (mgr != null && mgr.config().enabled) {
         Player player = e instanceof Player pl ? pl : null;
         AvatarManager.Subject subject = player != null
            ? AvatarManager.Subject.PLAYER
            : AvatarManager.Subject.mob(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString());
         if (player == null) {
            float max = mgr.config().mobs.maxDistance;
            if (mc.player == null || max > 0.0F && e.distanceToSqr(mc.player) > max * max) {
               acc.vroid$setFrame(null);
               return;
            }
         }

         if (mgr.avatarFor(e.getUUID(), subject) == null) {
            acc.vroid$setFrame(null);
         } else {
            FrameData f = acc.vroid$getFrame();
            if (f == null) {
               f = new FrameData();
            }

            f.id = e.getUUID();
            f.subject = subject;
            f.name = player != null ? player.getGameProfile().name() : e.getName().getString();
            f.mobHeight = 0.0F;
            if (player == null && mgr.config().mobs.matchMobSize) {
               float h = e.getDimensions(Pose.STANDING).height();
               if (h > 0.05F) {
                  f.mobHeight = h * mgr.config().mobs.mobSizeScale;
                  f.mobSizeMultiplier = mgr.mobSizeFor(subject.type());
               }
            }

            f.renderScale = Math.max(0.05F, state instanceof LivingEntityRenderState ls ? ls.scale * ls.ageScale : e.getScale() * e.getAgeScale());
            PoseInput p = f.pose;
            p.x = Mth.lerp(pt, e.xo, e.getX());
            p.y = Mth.lerp(pt, e.yo, e.getY());
            p.z = Mth.lerp(pt, e.zo, e.getZ());
            p.bodyYawDeg = Mth.rotLerp(pt, e.yBodyRotO, e.yBodyRot);
            float head = Mth.rotLerp(pt, e.yHeadRotO, e.yHeadRot);
            p.headYawDeg = Mth.wrapDegrees(head - p.bodyYawDeg);
            p.pitchDeg = Mth.lerp(pt, e.xRotO, e.getXRot());
            p.walkPos = e.walkAnimation.position(pt);
            p.walkSpeed = e.walkAnimation.speed(pt);
            p.crouching = e.isCrouching();
            p.swimAmount = e.getSwimAmount(pt);
            p.inWater = e.isInWater();
            p.fallFlying = e.isFallFlying();
            p.sleeping = e.getPose() == Pose.SLEEPING;
            p.riding = e.isPassenger();
            p.attackAnim = e.getSwingAnimation(pt);
            HumanoidArm main = e.getMainArm();
            SwingDescription cur = e.getCurrentSwing();
            InteractionHand hand = cur != null ? cur.hand() : InteractionHand.MAIN_HAND;
            HumanoidArm swing = hand == InteractionHand.MAIN_HAND ? main : main.getOpposite();
            p.attackRightArm = swing == HumanoidArm.RIGHT;
            p.ageTicks = e.tickCount + pt;
            p.light = state.lightCoords;
            p.overlay = OverlayTexture.pack(OverlayTexture.u(0.0F), OverlayTexture.v(e.hurtTime > 0 || e.deathTime > 0));
            f.invisible = e.isInvisible();
            f.firstPerson = player != null && FirstPersonHooks.isFirstPersonSelf(e);
            p.firstPersonHoldDeg = f.firstPerson && FirstPersonHooks.avatarHoldsItems() ? Math.max(0.0F, mgr.config().firstPerson.holdArmRaise) : 0.0F;
            p.expression = mgr.config().expressions.enabled ? pickExpression(e, p.sleeping, mgr) : "neutral";
            boolean zombie = player == null && mgr.zombieStyle(subject.type());
            p.zombieArmsDeg = zombie && mgr.config().mobs.zombieArmsForward ? (e instanceof Mob mob && mob.isAggressive() ? 100.0F : 82.0F) : 0.0F;
            WorldEffects.wind(p, mgr.config(), pt);
            if (player == null && mgr.config().social.enabled) {
               Vec3 look = SocialEngine.lookTarget(e.getUUID());
               if (look != null) {
                  double dx = look.x - e.getX();
                  double dz = look.z - e.getZ();
                  double dy = look.y - e.getEyeY();
                  float yaw = (float)Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
                  p.headYawDeg = Math.max(-75.0F, Math.min(75.0F, Mth.wrapDegrees(yaw - p.bodyYawDeg)));
                  p.pitchDeg = Math.max(-40.0F, Math.min(40.0F, (float)(-Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))))));
               }

               if (mgr.config().expressions.enabled) {
                  String ex = SocialEngine.expression(e);
                  if (ex == null && "neutral".equals(p.expression)) {
                     ex = SocialEngine.moodExpression(e);
                  }

                  if (ex != null) {
                     p.expression = ex;
                  }
               }
            }

            p.emote = null;
            p.emoteName = null;
            float emoteSpeed = mgr.config().animationSpeeds.of("emote");
            if (player != null && player == mc.player) {
               EmoteSet.Emote em = EmotePlayer.active();
               if (em != null) {
                  p.emote = em.clip();
                  p.emoteName = em.name();
                  p.emoteTime = EmotePlayer.clipTime(em, EmotePlayer.seconds() * emoteSpeed, EmotePlayer.loops(em));
               }
            } else if (player == null && mgr.config().social.enabled && mgr.config().social.emotes) {
               MobEmotes.Active a = MobEmotes.active(e);
               if (a != null) {
                  p.emote = a.emote.clip();
                  p.emoteName = a.emote.name();
                  p.emoteTime = MobEmotes.clipTime(a, emoteSpeed);
               }
            }

            double vx = (e.getX() - e.xo) * 20.0;
            double vy = (e.getY() - e.yo) * 20.0;
            double vz = (e.getZ() - e.zo) * 20.0;
            double yaw = Math.toRadians(p.bodyYawDeg);
            p.moveForward = (float)(vx * -Math.sin(yaw) + vz * Math.cos(yaw));
            p.moveLeft = (float)(vx * Math.cos(yaw) + vz * Math.sin(yaw));
            p.verticalSpeed = (float)vy;
            p.onGround = e.onGround();
            p.sprinting = e.isSprinting();
            p.climbing = e.onClimbable();
            p.creativeFlying = player != null && player.getAbilities().flying;
            p.vehicleLiving = e.getVehicle() instanceof LivingEntity;
            if (e.isUsingItem()) {
               p.useAnim = e.getUseItem().getUseAnimation().name();
               boolean mainHand = e.getUsedItemHand() == InteractionHand.MAIN_HAND;
               p.useRightHand = mainHand == (main == HumanoidArm.RIGHT);
            } else {
               p.useAnim = "NONE";
            }

            p.holdingWeapon = isWeapon(e.getMainHandItem());
            Direction bed = p.sleeping ? e.getBedOrientation() : null;
            p.bedDirX = bed != null ? bed.getStepX() : 0.0F;
            p.bedDirZ = bed != null ? bed.getStepZ() : 0.0F;
            f.worn.clear();
            f.worn.addAll(wornFor(e));
            acc.vroid$setFrame(f);
         }
      } else {
         acc.vroid$setFrame(null);
      }
   }

   public static List<AvatarManager.Worn> wornFor(LivingEntity e) {
      List<AvatarManager.Worn> out = new ArrayList<>(4);

      for (int i = 0; i < SLOTS.length; i++) {
         ItemStack stack = e.getItemBySlot(SLOTS[i]);
         if (!stack.isEmpty()) {
            int dye = stack.has(DataComponents.DYED_COLOR) ? ((DyedItemColor)stack.get(DataComponents.DYED_COLOR)).rgb() & 16777215 : -1;
            float durability = stack.isDamageableItem() && stack.getMaxDamage() > 0 ? 1.0F - (float)stack.getDamageValue() / stack.getMaxDamage() : -1.0F;
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            String asset = equipmentAsset(stack);
            String base = null;
            RunicSurvivalCompat.Identity runic = RunicSurvivalCompat.identify(stack, PIECES[i]);
            if (runic != null && !isSameSet(runic.material(), asset) && !isSameSet(runic.material(), setOfItem(id))) {
               base = id;
               id = runic.itemId();
               if (dye == -1 && runic.color() != -1 && (asset == null || !asset.startsWith("minecraft:") || asset.endsWith(":leather"))) {
                  dye = runic.color();
               }
            }

            EquipmentClientInfo info = equipmentInfo(stack);
            out.add(
               new AvatarManager.Worn(
                  id,
                  SLOT_NAMES[i],
                  dye,
                  durability,
                  paletteKey(stack, SLOTS[i], dye),
                  trimColor(stack),
                  asset,
                  base,
                  armorLayers(stack, info, dye),
                  trimLayers(stack, info)
               )
            );
         }
      }

      return out;
   }

   private static String setOfItem(String itemId) {
      if (itemId != null && itemId.startsWith("minecraft:")) {
         String p = itemId.substring(10);
         int u = p.indexOf(95);
         return u > 0 ? "minecraft:" + p.substring(0, u) : null;
      } else {
         return null;
      }
   }

   private static boolean isSameSet(String material, String asset) {
      if (asset != null && asset.startsWith("minecraft:")) {
         String set = ModConfig.materialKey(asset.substring(10));
         return ModConfig.materialKey(material).equals(set);
      } else {
         return false;
      }
   }

   public static String equipmentAsset(ItemStack stack) {
      Equippable eq = (Equippable)stack.get(DataComponents.EQUIPPABLE);
      return eq != null && !eq.assetId().isEmpty() ? ((ResourceKey)eq.assetId().get()).identifier().toString() : null;
   }

   private static int trimColor(ItemStack stack) {
      ArmorTrim trim = (ArmorTrim)stack.get(DataComponents.TRIM);
      if (trim == null) {
         return -1;
      }

      TrimMaterial mat = (TrimMaterial)trim.material().value();
      TextColor tc = mat.description().getStyle().getColor();
      return tc != null ? tc.getValue() & 16777215 : TRIM_COLORS.getOrDefault(mat.paletteId().getPath(), 11579568);
   }

   /** The textures Minecraft would draw this armor with, as {@link net.vroidmodel.core.item.ArmorSkin#armor} wants them. */
   private static String armorLayers(ItemStack stack, EquipmentClientInfo info, int dye) {
      if (info == null) {
         return null;
      }

      String main = layerStack(stack, info, LayerType.HUMANOID, dye);
      String legs = layerStack(stack, info, LayerType.HUMANOID_LEGGINGS, dye);
      return main.isEmpty() && legs.isEmpty() ? null : main + ";" + legs;
   }

   private static String layerStack(ItemStack stack, EquipmentClientInfo info, LayerType type, int dye) {
      StringBuilder out = new StringBuilder();
      int index = 0;

      for (Layer layer : info.getLayers(type)) {
         int tint = EquipmentLayerRenderer.getColorForLayer(layer, dye == -1 ? 0 : 0xFF000000 | dye);
         Identifier texture = layer.getTextureLocation(type);

         try {
            IClientItemExtensions ext = IClientItemExtensions.of(stack);
            if (ext != IClientItemExtensions.DEFAULT) {
               tint = ext.getArmorLayerTintColor(stack, layer, index, dye == -1 ? ext.getDefaultDyeColor(stack) : 0xFF000000 | dye);
            }

            texture = ClientHooks.getArmorTexture(stack, type, layer, texture);
         } catch (RuntimeException | LinkageError e) {
            // Another mod's armor hook failed: the plain texture is still right for nearly everything.
         }

         index++;
         if (tint != 0) {
            out.append(out.isEmpty() ? "" : "+").append(texture);
            if ((tint & 0xFFFFFF) != 0xFFFFFF) {
               out.append(String.format("#%06X", tint & 0xFFFFFF));
            }
         }
      }

      return out.toString();
   }

   /** The trim's pattern and colours for both armor layers, or null. */
   private static String trimLayers(ItemStack stack, EquipmentClientInfo info) {
      ArmorTrim trim = stack.get(DataComponents.TRIM);
      if (trim == null) {
         return null;
      }

      Identifier pattern = trim.pattern().value().assetId();
      Identifier palette = trim.material().value().paletteId();
      if (info != null) {
         for (EquipmentClientInfo.TrimOverride o : info.trimOverrides()) {
            if (o.predicate().matches(trim)) {
               pattern = o.textureId().orElse(pattern);
               palette = o.paletteId().orElse(null);
               break;
            }
         }
      }

      StringBuilder out = new StringBuilder();

      for (LayerType type : new LayerType[]{LayerType.HUMANOID, LayerType.HUMANOID_LEGGINGS}) {
         out.append(out.isEmpty() ? "" : ";").append(pattern.withPath(p -> "textures/" + type.trimAssetPrefix() + "/" + p + ".png"));
         if (palette != null) {
            out.append('@').append(palette.withPath(p -> "textures/palettes/" + p + ".png"));
         }
      }

      return out.toString();
   }

   private static EquipmentClientInfo equipmentInfo(ItemStack stack) {
      Equippable eq = stack.get(DataComponents.EQUIPPABLE);
      if (eq == null || eq.assetId().isEmpty()) {
         return null;
      }

      try {
         EquipmentAssetManager mgr = ((EquipmentAssetsAccessor)Minecraft.getInstance().getEntityRenderDispatcher()).vroid$equipmentAssets();
         EquipmentClientInfo info = mgr == null ? null : mgr.get(eq.assetId().get());
         return info == EquipmentAssetManager.MISSING ? null : info;
      } catch (RuntimeException | LinkageError e) {
         return null;
      }
   }

   private static String paletteKey(ItemStack stack, EquipmentSlot slot, int dye) {
      Equippable eq = (Equippable)stack.get(DataComponents.EQUIPPABLE);
      if (eq != null && !eq.assetId().isEmpty()) {
         Identifier asset = ((ResourceKey)eq.assetId().get()).identifier();
         boolean legs = slot == EquipmentSlot.LEGS;
         String layer = legs ? "humanoid_leggings" : "humanoid";
         Identifier texture = asset;
         boolean dyeable = asset.getPath().contains("leather") || stack.is(ItemTags.CAULDRON_CAN_REMOVE_DYE);
         Layer layerInfo = equipmentLayer((ResourceKey<EquipmentAsset>)eq.assetId().get(), legs);
         if (layerInfo != null) {
            texture = layerInfo.textureId();
            dyeable = layerInfo.dyeable().isPresent();
            if (dye == -1 && !"minecraft".equals(asset.getNamespace())) {
               dye = layerInfo.dyeable().flatMap(d -> d.colorWhenUndyed()).map(c -> c & 16777215).orElse(-1);
            }
         }

         String key = texture.getNamespace() + ":textures/entity/equipment/" + layer + "/" + texture.getPath() + ".png";
         if (dye != -1) {
            key = key + String.format("#%06X", dye);
         } else if (dyeable) {
            return null;
         }

         return key;
      } else {
         return null;
      }
   }

   private static Layer equipmentLayer(ResourceKey<EquipmentAsset> key, boolean legs) {
      try {
         EquipmentAssetManager mgr = ((EquipmentAssetsAccessor)Minecraft.getInstance().getEntityRenderDispatcher()).vroid$equipmentAssets();
         if (mgr == null) {
            return null;
         }

         EquipmentClientInfo info = mgr.get(key);
         if (info != null && info != EquipmentAssetManager.MISSING) {
            List<Layer> layers = info.getLayers(legs ? LayerType.HUMANOID_LEGGINGS : LayerType.HUMANOID);
            if (layers.isEmpty() && legs) {
               layers = info.getLayers(LayerType.HUMANOID);
            }

            return layers.isEmpty() ? null : layers.get(0);
         } else {
            return null;
         }
      } catch (RuntimeException | LinkageError e) {
         return null;
      }
   }

   private static boolean isWeapon(ItemStack stack) {
      if (stack.isEmpty()) {
         return false;
      }

      Item item = stack.getItem();
      return stack.has(DataComponents.WEAPON)
         || item instanceof BowItem
         || item instanceof CrossbowItem
         || item instanceof TridentItem
         || item instanceof MaceItem;
   }

   private static String pickExpression(LivingEntity e, boolean sleeping, AvatarManager mgr) {
      ExpressionPicker.Input in = new ExpressionPicker.Input();
      in.health = e.getHealth();
      in.maxHealth = e.getMaxHealth();
      in.sleeping = sleeping;
      in.holdingWeapon = isWeapon(e.getMainHandItem());
      if (e == Minecraft.getInstance().player && e instanceof Player player) {
         in.food = player.getFoodData().getFoodLevel();
         in.saturation = player.getFoodData().getSaturationLevel();

         for (MobEffectInstance fx : player.getActiveEffects()) {
            if (((MobEffect)fx.getEffect().value()).getCategory() == MobEffectCategory.BENEFICIAL) {
               in.beneficialEffect = true;
               break;
            }
         }
      }

      ModConfig.Expressions ex = mgr.config().expressions;
      return ExpressionPicker.pick(in, ex.priority, ex.smilingSaturation);
   }

   public static boolean submit(EntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector) {
      return submit(state, poseStack, collector, null);
   }

   public static boolean submit(EntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
      FrameData f = ((VrmStateAccess)state).vroid$getFrame();
      if (f == null) {
         return false;
      }

      AvatarManager mgr = VRoidModelClient.manager();
      if (mgr == null) {
         return false;
      }

      AvatarRuntime rt;
      try {
         AvatarManager.Subject subject = f.subject;
         if (state instanceof SheepRenderState sheep) {
            subject = subject.withWool(sheep.isSheared ? -1 : sheep.getWoolColor() & 16777215);
         }

         rt = mgr.select(f.id, f.name, f.worn, subject);
      } catch (RuntimeException ex) {
         VRoidModelClient.LOGGER.error("[vroidmodel] avatar selection failed", ex);
         return false;
      }

      if (rt == null) {
         return false;
      }

      boolean bodyPending = false;

      for (DrawBatch b : rt.batches()) {
         if (!b.hidden && !b.fromItem && b.owner.texturePending(b.prim.material)) {
            bodyPending = true;
         }
      }

      if (bodyPending) {
         return false;
      }

      if (f.invisible) {
         return true;
      }

      long frame = FrameCounter.frame;
      long now = System.nanoTime();
      long[] t = TIMES.computeIfAbsent(rt, k -> new long[]{-1L, now, 0L, -1L});
      boolean primary;
      if (frame != 0L) {
         primary = frame != t[0];
      } else {
         primary = now - t[1] > 2000000L;
      }

      ModConfig.Performance perf = mgr.config().performance;
      Minecraft mc = Minecraft.getInstance();
      boolean self = mc.player != null && f.id.equals(mc.player.getUUID());
      double d2 = state.distanceToCameraSq;
      boolean far = !self && perf.reducedRateDistance > 0.0F && d2 > (double)perf.reducedRateDistance * perf.reducedRateDistance;
      rt.setPhysicsActive(self || perf.physicsDistance <= 0.0F || d2 <= (double)perf.physicsDistance * perf.physicsDistance);
      double dt = 0.0;
      boolean reuse = false;
      if (primary) {
         t[0] = frame;
         t[2]++;
         boolean veryFar = far && perf.farRateDistance > 0.0F && d2 > (double)perf.farRateDistance * perf.farRateDistance;
         reuse = far && (veryFar ? (t[2] & 3L) != 0L : (t[2] & 1L) == 1L) && t[3] == rt.rebuilds() && LAST_ROOT.containsKey(rt);
         if (!reuse) {
            dt = Math.min(0.25, (now - t[1]) / 1.0E9);
            t[1] = now;
         }
      }

      ArmedEntityRenderState armed = state instanceof ArmedEntityRenderState a ? a : null;
      if (armed != null) {
         f.pose.rightArmPose = armed.rightArmPose != null ? armed.rightArmPose.name() : "EMPTY";
         f.pose.leftArmPose = armed.leftArmPose != null ? armed.leftArmPose.name() : "EMPTY";
      }

      LAST_WORN.put(f.id, List.copyOf(f.worn));
      AvatarPack pack = mgr.pack(mgr.avatarFor(f.id, f.subject));
      boolean mobSized = f.mobHeight > 0.0F;
      float scale = mobSized
         ? rt.scaleFor(f.mobHeight, f.mobSizeMultiplier)
         : rt.scaleFor(pack != null ? pack.targetHeight : 0.0F, (pack != null ? pack.scale : 1.0F) * mgr.config().scale) * f.renderScale;
      boolean fp = f.firstPerson && primary;
      float[] root;
      if (reuse) {
         root = LAST_ROOT.get(rt);
      } else {
         root = (float[])rt.prepare(f.pose, scale, dt, primary).clone();
         if (fp) {
            float off = mgr.config().firstPerson.bodyOffset;
            double yaw = Math.toRadians(f.pose.bodyYawDeg);
            root[12] += (float)(Math.sin(yaw) * off);
            root[14] -= (float)(Math.cos(yaw) * off);
         }

         rt.setHeadHidden(fp);
         rt.skin();
         groundEmote(rt, root, f.pose, mgr, primary, dt);
         if (primary) {
            LAST_ROOT.put(rt, root);
            t[3] = rt.rebuilds();
         }
      }

      int light = f.pose.light;
      float sd = perf.shineDistance;
      boolean shineOn = self || sd <= 0.0F || d2 <= (double)sd * sd;
      int overlay = f.pose.overlay;
      float lightK = -1.0F;

      for (int pass = 0; pass < 2; pass++) {
         for (DrawBatch b : rt.batches()) {
            if (!b.hidden) {
               boolean see = b.drawTranslucent();
               if (see == (pass == 1) && (!b.fromItem || !b.owner.texturePending(b.prim.material))) {
                  Identifier id = b.texture() instanceof Identifier i ? i : TextureUploader.white();
                  if (id != null) {
                     DrawBatch batch = b;
                     int color = b.argb();
                     int bl = b.glowLight(light);
                     float lift = see && b.fromItem ? 0.0025F : 0.0F;
                     RenderType type = !see
                        ? RenderTypes.entityCutout(id)
                        : (b.doubleSided ? RenderTypes.entityTranslucent(id) : RenderTypes.entityTranslucentCull(id));
                     collector.submitCustomGeometry(poseStack, type, (pose, vc) -> emit(batch, root, pose, vc, color, bl, overlay, lift));
                     if (b.metal != -1 && shineOn) {
                        if (lightK < 0.0F) {
                           lightK = lightFactor(light);
                        }

                        float lk = b.glow > 0.0F ? lightFactor(bl) : lightK;
                        Identifier env = TextureUploader.reflections(b.wetShine);
                        if (env != null) {
                           float opacity = Math.max(0.05F, b.opacity);
                           collector.submitCustomGeometry(
                              poseStack, RenderTypes.eyes(env), (pose, vc) -> emitReflection(batch, root, pose, vc, lk, opacity)
                           );
                        }
                     }
                  }
               }
            }
         }
      }

      boolean heldOnBody = !fp || mgr.config().firstPerson.hideHeldItems || FirstPersonHooks.avatarHoldsItems();
      if (armed != null && mgr.config().heldItems.enabled && heldOnBody) {
         submitHeld(rt, armed, true, root, scale, poseStack, collector, mgr, mobSized);
         submitHeld(rt, armed, false, root, scale, poseStack, collector, mgr, mobSized);
      }

      submitSpeech(f, state, poseStack, collector, camera, mgr);
      return true;
   }

   private static void groundEmote(AvatarRuntime rt, float[] root, PoseInput p, AvatarManager mgr, boolean primary, double dt) {
      boolean on = p.emote != null && !p.sleeping && !p.riding && mgr.config().grounded(p.emoteName);
      float[] g = GROUND.get(rt);
      if (on || g != null && !(Math.abs(g[0]) < 1.0E-4F)) {
         if (g == null) {
            g = new float[1];
            GROUND.put(rt, g);
         }

         float target = 0.0F;
         if (on) {
            target = Math.max(-1.5F, Math.min(1.5F, -rt.lowestPoint(root)));
         }

         if (primary) {
            float k = (float)(1.0 - Math.exp(-12.0 * Math.max(0.0, dt)));
            g[0] += (target - g[0]) * (dt <= 0.0 ? 1.0F : k);
         }

         root[13] += g[0];
      } else {
         if (g != null) {
            g[0] = 0.0F;
         }
      }
   }

   private static void submitSpeech(
      FrameData f, EntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, AvatarManager mgr
   ) {
      if (camera != null && !f.subject.player()) {
         SpeechBubbles.Bubble b = SpeechBubbles.get(f.id);
         if (b != null) {
            float max = mgr.config().social.bubbleDistance;
            if (!(state.distanceToCameraSq > (double)max * max)) {
               float top = Math.max(0.6F, state.boundingBoxHeight) - 0.25F;
               int n = b.lines().size();

               for (int i = 0; i < n; i++) {
                  float y = top + (n - 1 - i) * 0.27F;
                  collector.submitNameTag(poseStack, new Vec3(0.0, y, 0.0), 0, Component.literal(b.lines().get(i)), true, 15728880, camera);
               }
            }
         }
      }
   }

   private static void submitHeld(
      AvatarRuntime rt,
      ArmedEntityRenderState armed,
      boolean right,
      float[] root,
      float scale,
      PoseStack poseStack,
      SubmitNodeCollector collector,
      AvatarManager mgr,
      boolean fullScale
   ) {
      ItemStackRenderState item = right ? armed.rightHandItemState : armed.leftHandItemState;
      if (item != null && !item.isEmpty()) {
         float[] m = rt.handSocket(right, root, scale, mgr.config().heldItems, fullScale);
         if (m != null) {
            poseStack.pushPose();
            poseStack.mulPose(new Matrix4f().set(m));
            item.submit(poseStack, collector, armed.lightCoords, OverlayTexture.NO_OVERLAY, armed.outlineColor);
            poseStack.popPose();
         }
      }
   }

   private static float lightFactor(int packed) {
      int block = packed >>> 4 & 15;
      int sky = packed >>> 20 & 15;
      ClientLevel level = Minecraft.getInstance().level;
      int darken = level != null ? level.getSkyDarken() : 0;
      float l = Math.max(block, Math.max(0, sky - darken)) / 15.0F;
      return 0.15F + 0.85F * l * l;
   }

   private static void toView(DrawBatch b, float[] root, com.mojang.blaze3d.vertex.PoseStack.Pose pose) {
      pose.pose().get(PM);
      pose.normal().get(NM);

      for (int c = 0; c < 4; c++) {
         for (int r = 0; r < 4; r++) {
            M[c * 4 + r] = PM[r] * root[c * 4] + PM[4 + r] * root[c * 4 + 1] + PM[8 + r] * root[c * 4 + 2] + PM[12 + r] * root[c * 4 + 3];
         }
      }

      for (int c = 0; c < 3; c++) {
         for (int r = 0; r < 3; r++) {
            NR[c * 3 + r] = NM[r] * root[c * 4] + NM[3 + r] * root[c * 4 + 1] + NM[6 + r] * root[c * 4 + 2];
         }
      }

      int n = b.prim.vertexCount;
      if (b.viewPos == null || b.viewPos.length != n * 3) {
         b.viewPos = new float[n * 3];
         b.viewNrm = new float[n * 3];
         b.viewStamp = -1;
      }

      if (b.viewStamp != b.skinStamp || !Arrays.equals(b.viewM, M)) {
         System.arraycopy(M, 0, b.viewM, 0, 16);
         b.viewStamp = b.skinStamp;
         float[] pos = b.outPos;
         float[] nrm = b.outNrm;
         float[] vp = b.viewPos;
         float[] vn = b.viewNrm;
         float m0 = M[0];
         float m1 = M[1];
         float m2 = M[2];
         float m4 = M[4];
         float m5 = M[5];
         float m6 = M[6];
         float m8 = M[8];
         float m9 = M[9];
         float m10 = M[10];
         float m12 = M[12];
         float m13 = M[13];
         float m14 = M[14];
         float n0 = NR[0];
         float n1 = NR[1];
         float n2 = NR[2];
         float n3 = NR[3];
         float n4 = NR[4];
         float n5 = NR[5];
         float n6 = NR[6];
         float n7 = NR[7];
         float n8 = NR[8];

         for (int i = 0; i < n * 3; i += 3) {
            float px = pos[i];
            float py = pos[i + 1];
            float pz = pos[i + 2];
            vp[i] = m0 * px + m4 * py + m8 * pz + m12;
            vp[i + 1] = m1 * px + m5 * py + m9 * pz + m13;
            vp[i + 2] = m2 * px + m6 * py + m10 * pz + m14;
            float nx0 = nrm[i];
            float ny0 = nrm[i + 1];
            float nz0 = nrm[i + 2];
            float nx = n0 * nx0 + n3 * ny0 + n6 * nz0;
            float ny = n1 * nx0 + n4 * ny0 + n7 * nz0;
            float nz = n2 * nx0 + n5 * ny0 + n8 * nz0;
            float l = nx * nx + ny * ny + nz * nz;
            if (l > 1.0E-16F) {
               l = (float)(1.0 / Math.sqrt(l));
               nx *= l;
               ny *= l;
               nz *= l;
            } else {
               nx = 0.0F;
               ny = 1.0F;
               nz = 0.0F;
            }

            vn[i] = nx;
            vn[i + 1] = ny;
            vn[i + 2] = nz;
         }
      }
   }

   private static void emit(
      DrawBatch b, float[] root, com.mojang.blaze3d.vertex.PoseStack.Pose pose, VertexConsumer vc, int color, int light, int overlay, float lift
   ) {
      toView(b, root, pose);
      int[] q = b.quads();
      float[] vp = b.viewPos;
      float[] vn = b.viewNrm;
      float[] uv = b.prim.uvs;

      for (int v : q) {
         int i = v * 3;
         vc.addVertex(vp[i] + vn[i] * lift, vp[i + 1] + vn[i + 1] * lift, vp[i + 2] + vn[i + 2] * lift)
            .setColor(color)
            .setUv(uv[v * 2], uv[v * 2 + 1])
            .setOverlay(overlay)
            .setLight(light)
            .setNormal(vn[i], vn[i + 1], vn[i + 2]);
      }
   }

   /**
    * Lays the mirrored surroundings over a surface. Colour and lookup are worked out per vertex, the picture itself is sampled per pixel.
    */
   private static void emitReflection(
      DrawBatch b, float[] root, com.mojang.blaze3d.vertex.PoseStack.Pose pose, VertexConsumer vc, float light, float opacity
   ) {
      toView(b, root, pose);
      int n = b.prim.vertexCount;
      float[] vp = b.viewPos;
      float[] vn = b.viewNrm;
      if (b.shineCol == null || b.shineCol.length != n) {
         b.shineCol = new int[n];
         b.shineUv = new float[n * 2];
      }

      int[] col = b.shineCol;
      float[] uv = b.shineUv;

      for (int v = 0; v < n; v++) {
         int i = v * 3;
         float px = vp[i];
         float py = vp[i + 1];
         float pz = vp[i + 2];
         float nx = vn[i];
         float ny = vn[i + 1];
         float nz = vn[i + 2];
         float vl = px * px + py * py + pz * pz;
         float inv = vl > 1.0E-12F ? (float)(-1.0 / Math.sqrt(vl)) : 0.0F;
         float vx = px * inv;
         float vy = py * inv;
         float vz = pz * inv;
         float facing = nx * vx + ny * vy + nz * vz;
         float d = 2.0F * facing;
         uv[v * 2] = ReflectionMap.u(d * nx - vx, d * nz - vz);
         uv[v * 2 + 1] = ReflectionMap.v(d * ny - vy);
         col[v] = ReflectionMap.tint(b.metal, b.wetShine, b.metalStrength, facing, light, opacity);
      }

      for (int v : b.shineQuads()) {
         int i = v * 3;
         // A hair closer to the camera than the surface itself, so the two don't fight.
         vc.addVertex(vp[i] * 0.9985F, vp[i + 1] * 0.9985F, vp[i + 2] * 0.9985F)
            .setColor(col[v])
            .setUv(uv[v * 2], uv[v * 2 + 1])
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(15728880)
            .setNormal(vn[i], vn[i + 1], vn[i + 2]);
      }
   }
}
