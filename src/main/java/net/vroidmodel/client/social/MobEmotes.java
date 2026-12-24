package net.vroidmodel.client.social;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.vroidmodel.client.EmotePlayer;
import net.vroidmodel.client.VRoidModelClient;
import net.vroidmodel.config.ModConfig;
import net.vroidmodel.core.AvatarManager;
import net.vroidmodel.core.AvatarPack;
import net.vroidmodel.core.anim.EmoteSet;
import net.vroidmodel.core.social.EmoteContexts;

public final class MobEmotes {
   public static final int IDLE = 0;
   public static final int TALK = 1;
   public static final int MUSIC = 2;
   public static final int REACT = 3;
   public static final int URGENT = 4;
   private static final Map<UUID, MobEmotes.Active> ACTIVE = new ConcurrentHashMap<>();
   private static final Map<UUID, Long> REST = new ConcurrentHashMap<>();
   private static final Set<String> KEEP_WHEN_HIT = Set.of("hurt", "fight", "scared", "taunt", "angry");

   private MobEmotes() {
   }

   private static ModConfig config() {
      return VRoidModelClient.manager().config();
   }

   static EmoteSet emotesOf(LivingEntity e) {
      AvatarManager mgr = VRoidModelClient.manager();
      if (mgr == null) {
         return null;
      }

      String type = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
      AvatarPack pack = mgr.pack(mgr.avatarForMob(e.getUUID(), type));
      if (pack != null && pack.emotes != null && pack.emotes.size() > 0) {
         return pack.emotes;
      }

      EmoteSet shared = VRoidModelClient.sharedEmotes();
      return shared != null && shared.size() > 0 ? shared : null;
   }

   public static EmoteSet.Emote find(LivingEntity e, String context) {
      EmoteSet set = emotesOf(e);
      return set != null && context != null ? set.find(EmoteContexts.names(context, config().social.emoteNames).toArray(new String[0])) : null;
   }

   public static boolean play(LivingEntity e, String context, float seconds, int priority) {
      if (e != null && config().social.emotes && config().social.enabled) {
         MobEmotes.Active cur = active(e);
         if (cur != null && cur.priority > priority) {
            return false;
         } else {
            EmoteSet.Emote em = find(e, context);
            if (em == null) {
               return false;
            } else {
               long now = System.nanoTime();
               boolean loop = config().loops(em.name(), em.loop());
               float len = Math.max(0.2F, em.clip().duration());
               float secs = loop ? (seconds > 0.0F ? seconds : len) : len;
               if (cur != null && cur.emote.name().equals(em.name()) && cur.loop && loop) {
                  cur.until = Math.max(cur.until, now + (long)(secs * 1.0E9));
                  return true;
               } else {
                  ACTIVE.put(e.getUUID(), new MobEmotes.Active(em, context, loop, priority, now, now + (long)(secs * 1.0E9), e.position()));
                  return true;
               }
            }
         }
      } else {
         return false;
      }
   }

   public static boolean extend(LivingEntity e, String context, float seconds) {
      MobEmotes.Active a = active(e);
      if (a != null && context.equals(a.context) && a.loop) {
         a.until = Math.max(a.until, System.nanoTime() + (long)(seconds * 1.0E9));
         return true;
      } else {
         return false;
      }
   }

   public static void stop(UUID id) {
      ACTIVE.remove(id);
   }

   public static void clear() {
      ACTIVE.clear();
      REST.clear();
   }

   static boolean rested(UUID id) {
      Long r = REST.get(id);
      return r == null || System.nanoTime() > r;
   }

   public static MobEmotes.Active active(LivingEntity e) {
      MobEmotes.Active a = ACTIVE.get(e.getUUID());
      if (a == null) {
         return null;
      }

      long now = System.nanoTime();
      boolean keep = KEEP_WHEN_HIT.contains(a.context);
      boolean moved = e.position().distanceToSqr(a.startPos) > 0.12249999999999998;
      boolean falling = Math.abs(e.getY() - e.yo) > 0.08;
      boolean interrupted = !e.isAlive()
         || e.isPassenger()
         || e.isInWater()
         || falling && !keep
         || !keep && (moved || e.hurtTime > 0 || e instanceof Mob m && m.isAggressive());
      if (!interrupted && now <= a.until) {
         return a;
      }

      ACTIVE.remove(e.getUUID());
      if (a.priority <= 2) {
         REST.put(e.getUUID(), now + (long)((2.0 + Math.random() * 5.0) * 1.0E9));
      }

      return null;
   }

   public static float clipTime(MobEmotes.Active a, float speed) {
      return EmotePlayer.clipTime(a.emote, a.seconds() * speed, a.loop);
   }

   public static boolean playing(UUID id) {
      return ACTIVE.containsKey(id);
   }

   public static MobEmotes.Active get(UUID id) {
      return ACTIVE.get(id);
   }

   static void forget(Set<UUID> keep) {
      ACTIVE.keySet().removeIf(id -> !keep.contains(id));
      REST.keySet().removeIf(id -> !keep.contains(id));
   }

   public static final class Active {
      public final EmoteSet.Emote emote;
      public final String context;
      public final boolean loop;
      final int priority;
      final long start;
      long until;
      final Vec3 startPos;

      Active(EmoteSet.Emote emote, String context, boolean loop, int priority, long start, long until, Vec3 startPos) {
         this.emote = emote;
         this.context = context;
         this.loop = loop;
         this.priority = priority;
         this.start = start;
         this.until = until;
         this.startPos = startPos;
      }

      public float seconds() {
         return (float)(System.nanoTime() - this.start) / 1.0E9F;
      }
   }
}
