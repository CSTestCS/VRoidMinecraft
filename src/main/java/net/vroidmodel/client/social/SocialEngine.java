package net.vroidmodel.client.social;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.vroidmodel.client.VRoidModelClient;
import net.vroidmodel.config.ModConfig;
import net.vroidmodel.core.AvatarManager;
import net.vroidmodel.core.AvatarPack;
import net.vroidmodel.core.social.Dialogue;
import net.vroidmodel.core.social.EmoteContexts;
import net.vroidmodel.core.social.Persona;
import net.vroidmodel.core.social.SocialState;
import net.vroidmodel.core.social.SocialStore;
import net.vroidmodel.core.social.Talk;

public final class SocialEngine {
   private static SocialStore store = SocialStore.memory();
   private static Dialogue dialogue = Dialogue.empty();
   private static final Random RNG = new Random();
   private static final Map<UUID, SocialEngine.Live> LIVE = new HashMap<>();
   private static final Map<String, Float> TOGETHER = new HashMap<>();
   private static final Map<UUID, Long> PLAYER_HIT = new HashMap<>();
   private static final Map<UUID, LivingEntity> HIT_ENTITIES = new HashMap<>();
   private static final Map<UUID, Long> GIFTS_TODAY = new HashMap<>();
   private static final List<SocialEngine.Playing> PLAYING = new ArrayList<>();
   static UUID talkingWith;
   private static int scanTimer;
   private static int saveTimer;
   private static long lastConversation;
   private static String lastWeather;
   private static String lastTime;
   private static final Map<UUID, Object[]> MOOD_CACHE = new HashMap<>();
   private static final Set<String> GIFT_WORDS = Set.of(
      "wheat",
      "seeds",
      "carrot",
      "potato",
      "beetroot",
      "apple",
      "bone",
      "fish",
      "cod",
      "salmon",
      "emerald",
      "diamond",
      "gold",
      "cake",
      "cookie",
      "berries",
      "melon",
      "pumpkin",
      "flower",
      "rose",
      "tulip",
      "dandelion",
      "poppy",
      "orchid",
      "allium",
      "lily",
      "daisy",
      "sugar",
      "honey",
      "kelp",
      "bamboo",
      "hay"
   );
   private static final Map<UUID, LivingEntity> HOSTILES_SEEN = new HashMap<>();
   private static final Map<UUID, Vec3> LAST_POS = new HashMap<>();

   private SocialEngine() {
   }

   public static List<String> loadDialogue(Path dir) {
      Dialogue d = Dialogue.empty();
      InputStream in = SocialEngine.class.getResourceAsStream("/assets/vroidmodel/dialogue/default.json");
      if (in != null) {
         d.load(in);
      }

      d.loadFolder(dir);
      dialogue = d;
      LIVE.values().forEach(l -> l.persona = null);
      return d.errors;
   }

   public static Dialogue dialogue() {
      return dialogue;
   }

   public static void openWorld(Path dir, String worldFile, String worldName) {
      store.saveIfDirty();
      store = SocialStore.open(dir, SocialStore.fileNameFor(worldFile), worldName);
      if (store.loadError != null) {
         VRoidModelClient.LOGGER.warn("[vroidmodel] {}", store.loadError);
      }

      LIVE.clear();
      TOGETHER.clear();
      PLAYING.clear();
      SpeechBubbles.clear();
      MobEmotes.clear();
      MusicTracker.clear();
      HOSTILES_SEEN.clear();
      lastWeather = null;
      lastTime = null;
   }

   public static void closeWorld() {
      store.saveIfDirty();
      store = SocialStore.memory();
      LIVE.clear();
      PLAYING.clear();
      SpeechBubbles.clear();
      MobEmotes.clear();
      MusicTracker.clear();
      HOSTILES_SEEN.clear();
      talkingWith = null;
   }

   public static SocialStore store() {
      return store;
   }

   private static ModConfig.Social cfg() {
      return VRoidModelClient.manager().config().social;
   }

   private static String typeOf(Entity e) {
      return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
   }

   public static boolean isCharacter(LivingEntity e) {
      return e != null && !(e instanceof Player) && cfg().enabled ? VRoidModelClient.manager().avatarForMob(e.getUUID(), typeOf(e)) != null : false;
   }

   public static boolean isFriendly(LivingEntity e) {
      boolean aggressive = e instanceof Mob m && m.isAggressive();
      return e instanceof NeutralMob ? !aggressive : !(e instanceof Enemy) && !aggressive;
   }

   static boolean isHostile(LivingEntity e) {
      if (e instanceof Player || !e.isAlive()) {
         return false;
      } else {
         return !(e instanceof NeutralMob) ? e instanceof Enemy : e instanceof Mob m && m.isAggressive();
      }
   }

   public static boolean canTalk(LivingEntity e) {
      return e != null && e.isAlive() && isCharacter(e) && isFriendly(e);
   }

   private static SocialEngine.Live live(LivingEntity e) {
      SocialEngine.Live l = LIVE.computeIfAbsent(e.getUUID(), SocialEngine.Live::new);
      l.entity = e;
      l.type = typeOf(e);
      if (l.persona == null) {
         AvatarManager mgr = VRoidModelClient.manager();
         AvatarPack pack = mgr.pack(mgr.avatarForMob(e.getUUID(), l.type));
         Persona.Spec spec = pack != null ? pack.persona : null;
         l.persona = Persona.of(e.getUUID(), spec);
         l.lines = spec != null ? spec.lines : null;
      }

      return l;
   }

   public static Persona persona(LivingEntity e) {
      SocialEngine.Live l = live(e);
      SocialState s = store.get(e.getUUID().toString());
      if (e.hasCustomName()) {
         return l.persona.withName(e.getCustomName().getString());
      } else {
         return s.name != null && !s.name.isBlank() ? l.persona.withName(s.name) : l.persona;
      }
   }

   public static SocialState state(LivingEntity e) {
      return store.get(e.getUUID().toString());
   }

   static long day(ClientLevel level) {
      return Math.floorDiv(level.getOverworldClockTime(), 24000L);
   }

   static String timeOfDay(ClientLevel level) {
      long t = Math.floorMod(level.getOverworldClockTime(), 24000L);
      if (t < 1000L || t >= 23000L) {
         return "morning";
      } else if (t < 11500L) {
         return "day";
      } else {
         return t < 13500L ? "evening" : "night";
      }
   }

   static String biome(ClientLevel level, BlockPos pos) {
      try {
         return Dialogue.biomeCategory(level.getBiome(pos).unwrapKey().map(k -> k.identifier().toString()).orElse("plains"));
      } catch (Exception e) {
         return "plains";
      }
   }

   static String weather(ClientLevel level, String biome) {
      if (level.isThundering()) {
         return "thunder";
      } else if (!level.isRaining()) {
         return "clear";
      } else {
         return "snowy".equals(biome) ? "snow" : (!"desert".equals(biome) && !"savanna".equals(biome) && !"nether".equals(biome) ? "rain" : "clear");
      }
   }

   static Talk.World world(LivingEntity at) {
      Minecraft mc = Minecraft.getInstance();
      ClientLevel level = mc.level;
      String b = biome(level, at.blockPosition());
      Player p = mc.player;
      return new Talk.World(
         day(level), b, weather(level, b), timeOfDay(level), p != null ? p.getUUID().toString() : null, p != null ? p.getGameProfile().name() : null
      );
   }

   static Dialogue.Mood mood(LivingEntity e) {
      long now = System.nanoTime();
      Object[] c = MOOD_CACHE.get(e.getUUID());
      if (c != null && now - (Long)c[1] < 500000000L) {
         return (Dialogue.Mood)c[0];
      }

      Dialogue.Mood m = computeMood(e);
      MOOD_CACHE.put(e.getUUID(), new Object[]{m, now});
      return m;
   }

   private static Dialogue.Mood computeMood(LivingEntity e) {
      SocialEngine.Live l = live(e);
      Persona p = l.persona;
      SocialState s = state(e);
      long now = System.nanoTime();
      float hp = e.getMaxHealth() > 0.0F ? e.getHealth() / e.getMaxHealth() : 1.0F;
      boolean hurtRecently = l.hurtAt != 0L && now - l.hurtAt < 10000000000L;
      LivingEntity enemy = nearestHostile(e, 10.0);
      if (hurtRecently) {
         return p.bravery() > 0.6F ? Dialogue.Mood.ANGRY : Dialogue.Mood.SCARED;
      } else if (enemy != null) {
         return p.bravery() > 0.7F ? Dialogue.Mood.ANGRY : Dialogue.Mood.SCARED;
      } else if (hp < 0.4F) {
         return Dialogue.Mood.SAD;
      } else {
         ClientLevel level = Minecraft.getInstance().level;
         long day = day(level);
         SocialState.Memory grief = s.latest("friend_died");
         if (grief != null && day - grief.day <= 2L) {
            return Dialogue.Mood.SAD;
         } else {
            String tod = timeOfDay(level);
            if ((tod.equals("night") || tod.equals("evening")) && p.archetype() == Persona.Archetype.SLEEPY) {
               return Dialogue.Mood.TIRED;
            } else if (tod.equals("night") && p.chattiness() < 0.5F) {
               return Dialogue.Mood.TIRED;
            } else {
               String b = biome(level, e.blockPosition());
               String w = weather(level, b);
               Player player = Minecraft.getInstance().player;
               if (player != null && s.affinityOf(player.getUUID().toString()) <= -20 && e.distanceToSqr(player) < 64.0) {
                  return Dialogue.Mood.ANGRY;
               } else if (w.equals("rain") && !p.likesRain()) {
                  return p.archetype() == Persona.Archetype.GRUMPY ? Dialogue.Mood.ANGRY : Dialogue.Mood.SAD;
               } else if (w.equals("thunder")) {
                  return p.bravery() > 0.6F ? Dialogue.Mood.CONTENT : Dialogue.Mood.SCARED;
               } else if (w.equals("rain") && p.likesRain()) {
                  return Dialogue.Mood.HAPPY;
               } else if (b.equals(p.likedBiome())) {
                  return Dialogue.Mood.HAPPY;
               } else if (b.equals(p.dislikedBiome())) {
                  return p.archetype() == Persona.Archetype.GRUMPY ? Dialogue.Mood.ANGRY : Dialogue.Mood.SAD;
               } else {
                  return player != null && s.affinityOf(player.getUUID().toString()) >= 30 && e.distanceToSqr(player) < 64.0
                     ? Dialogue.Mood.HAPPY
                     : Dialogue.Mood.CONTENT;
               }
            }
         }
      }
   }

   static Talk.Speaker speaker(LivingEntity e) {
      SocialEngine.Live l = live(e);
      return new Talk.Speaker(e.getUUID().toString(), persona(e), state(e), mood(e), l.lines);
   }

   public static Vec3 lookTarget(UUID id) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null || mc.player == null) {
         return null;
      }

      if (id.equals(talkingWith)) {
         return mc.player.getEyePosition();
      }

      SpeechBubbles.Bubble b = SpeechBubbles.get(id);
      UUID to = b != null ? b.to() : null;
      if (to == null) {
         for (SocialEngine.Playing pl : PLAYING) {
            for (SocialEngine.Line ln : pl.lines) {
               if (ln.speaker.equals(id) && ln.to != null) {
                  to = ln.to;
               }
            }
         }
      }

      if (to == null) {
         return null;
      }

      if (to.equals(mc.player.getUUID())) {
         return mc.player.getEyePosition();
      }

      SocialEngine.Live other = LIVE.get(to);
      return other != null && other.entity != null && other.entity.isAlive() ? other.entity.getEyePosition() : null;
   }

   public static String expression(LivingEntity e) {
      return !e.getUUID().equals(talkingWith) && !SpeechBubbles.speaking(e.getUUID()) ? null : moodExpression(e);
   }

   public static String moodExpression(LivingEntity e) {
      if (e instanceof Enemy || e instanceof NeutralMob && isHostile(e)) {
         return e instanceof Mob m && m.isAggressive() ? "angry" : null;
      } else {
         return !isCharacter(e) ? null : expressionFor(mood(e));
      }
   }

   public static String expressionFor(Dialogue.Mood m) {
      return switch (m) {
         case HAPPY -> "smiling";
         case SAD -> "sad";
         case SCARED -> "scared";
         case ANGRY -> "angry";
         case TIRED -> "tired";
         default -> null;
      };
   }

   static void speak(LivingEntity e, String text, UUID to) {
      speak(e, text, to, null);
   }

   static void speak(LivingEntity e, String text, UUID to, String topic) {
      if (text != null && !text.isBlank()) {
         SpeechBubbles.say(e.getUUID(), text, to, cfg().bubbleSeconds);
         if (cfg().emotes) {
            String ctx = EmoteContexts.forTopic(topic, mood(e), persona(e).archetype());
            float secs = SpeechBubbles.duration(text, cfg().bubbleSeconds);
            int pri = ctx == null ? 1 : (!ctx.equals("hurt") && !ctx.equals("scared") && !ctx.equals("fight") ? 3 : 4);
            if (ctx == null || !MobEmotes.play(e, ctx, secs, pri)) {
               MobEmotes.play(e, "talk", secs, 1);
            }
         }

         if (cfg().showInChat) {
            Player p = Minecraft.getInstance().player;
            if (p != null) {
               p.sendSystemMessage(Component.literal("<" + persona(e).name() + "> " + text));
            }
         }
      }
   }

   private static void sayTopic(LivingEntity e, String topic, Map<String, String> vars, UUID to) {
      String s = Talk.line(dialogue, speaker(e), world(e), topic, vars, RNG);
      speak(e, s, to, topic);
   }

   public static void onPlayerAttack(Entity target) {
      if (target instanceof LivingEntity le && !(target instanceof Player)) {
         PLAYER_HIT.put(target.getUUID(), System.nanoTime());
         HIT_ENTITIES.put(target.getUUID(), le);
      }
   }

   public static void onPlayerUse(Entity target, ItemStack stack) {
      if (target instanceof LivingEntity le && !stack.isEmpty() && canTalk(le)) {
         String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
         boolean gift = stack.has(DataComponents.FOOD);

         for (String w : GIFT_WORDS) {
            gift |= id.contains(w);
         }

         if (gift) {
            Player p = Minecraft.getInstance().player;
            if (p != null) {
               SocialState s = state(le);
               long day = day(Minecraft.getInstance().level);
               String pid = p.getUUID().toString();
               String item = stack.getHoverName().getString();
               boolean already = s.latest("player_gift") != null && s.latest("player_gift").day == day && s.latest("player_gift").what.equals(item);
               s.remember(
                  new SocialState.Memory(day, "player_gift", pid, p.getGameProfile().name(), item, biome(Minecraft.getInstance().level, le.blockPosition()))
               );
               long count = GIFTS_TODAY.merge(le.getUUID(), 1L, Long::sum);
               if (count <= 3L) {
                  s.addAffinity(pid, already ? 2 : 6);
               }

               store.markDirty();
               sayTopic(le, "gift.thanks", Map.of("item", item), p.getUUID());
            }
         }
      }
   }

   static String talk(LivingEntity e, String topic, String target) {
      Player p = Minecraft.getInstance().player;
      if (p == null) {
         return "...";
      }

      SocialState s = state(e);
      String pid = p.getUUID().toString();
      long day = day(Minecraft.getInstance().level);
      Talk.Speaker sp = speaker(e);
      String reply = Talk.reply(dialogue, sp, world(e), topic, target, RNG);
      String replyTopic0 = Talk.lastTopic();
      switch (topic) {
         case "compliment":
            s.addAffinity(pid, s.affinityOf(pid) > 60 ? 1 : 4);
            break;
         case "insult":
            s.addAffinity(pid, -8);
      }

      Long last = s.lastTalk.get(pid);
      if (last == null || last < day) {
         s.addAffinity(pid, 2);
         s.remember(new SocialState.Memory(day, "talked_player", pid, p.getGameProfile().name(), "", biome(Minecraft.getInstance().level, e.blockPosition())));
      }

      if (!topic.equals("greet") || last != null) {
         s.lastTalk.put(pid, day);
      }

      String replyTopic = replyTopic0;
      store.markDirty();
      speak(e, reply, p.getUUID(), replyTopic);
      return reply;
   }

   static String greet(LivingEntity e) {
      talkingWith = e.getUUID();
      String g = talk(e, "greet", null);
      Player p = Minecraft.getInstance().player;
      if (p != null) {
         state(e).lastTalk.put(p.getUUID().toString(), day(Minecraft.getInstance().level));
      }

      return g;
   }

   static void endTalk() {
      talkingWith = null;
   }

   static List<String> knownNames(LivingEntity e) {
      return new ArrayList<>(state(e).known.values());
   }

   public static void tick(Minecraft mc) {
      if (mc.level != null && mc.player != null) {
         if (!cfg().enabled) {
            PLAYING.clear();
         } else {
            playConversations();
            if (++saveTimer >= 1200) {
               saveTimer = 0;
               store.saveIfDirty();
            }

            if (++scanTimer >= 10) {
               scanTimer = 0;
               scan(mc);
            }
         }
      }
   }

   private static void playConversations() {
      long now = System.nanoTime();
      Iterator<SocialEngine.Playing> it = PLAYING.iterator();

      while (it.hasNext()) {
         SocialEngine.Playing pl = it.next();
         if (now >= pl.nextAt) {
            if (pl.next >= pl.lines.size()) {
               it.remove();
            } else {
               SocialEngine.Line ln = pl.lines.get(pl.next++);
               SocialEngine.Live sp = LIVE.get(ln.speaker);
               if (sp != null && sp.entity != null && sp.entity.isAlive() && !sp.dead) {
                  speak(sp.entity, ln.text, ln.to, ln.topic);
                  pl.nextAt = now + (long)(SpeechBubbles.duration(ln.text, cfg().bubbleSeconds) * 1.0E9 * 0.85);
               } else {
                  it.remove();
               }
            }
         }
      }
   }

   private static void scan(Minecraft mc) {
      ClientLevel level = mc.level;
      Player player = mc.player;
      ModConfig.Social c = cfg();
      long now = System.nanoTime();
      double range = c.range;
      long day = day(level);
      List<LivingEntity> chars = new ArrayList<>();
      List<LivingEntity> hostiles = new ArrayList<>();

      for (Entity en : level.entitiesForRendering()) {
         if (en instanceof LivingEntity le && !(en instanceof Player) && !(en.distanceToSqr(player) > range * range)) {
            if (isHostile(le)) {
               hostiles.add(le);
            }

            if (le.isAlive() && isCharacter(le)) {
               chars.add(le);
            }
         }
      }

      Set<UUID> seen = new HashSet<>();

      for (LivingEntity e : chars) {
         SocialEngine.Live l = live(e);
         seen.add(e.getUUID());
         l.lastSeen = now;
         float hp = e.getHealth();
         if (l.lastHealth >= 0.0F && hp < l.lastHealth - 0.01F) {
            onHurt(e, l, hostiles, day);
         }

         l.lastHealth = hp;
      }

      for (SocialEngine.Live l : new ArrayList<>(LIVE.values())) {
         if (!l.dead && l.entity != null && (l.entity.isDeadOrDying() || l.entity.isRemoved() && l.entity.getRemovalReason() == RemovalReason.KILLED)) {
            l.dead = true;
            onDeath(l.entity, true, chars, day);
         }
      }

      Iterator<Entry<UUID, LivingEntity>> it = HIT_ENTITIES.entrySet().iterator();

      while (it.hasNext()) {
         Entry<UUID, LivingEntity> en = it.next();
         LivingEntity v = en.getValue();
         Long at = PLAYER_HIT.get(en.getKey());
         if (at != null && now - at <= 8000000000L) {
            if (v.isDeadOrDying() || v.isRemoved() && v.getRemovalReason() == RemovalReason.KILLED) {
               it.remove();
               if (!LIVE.containsKey(en.getKey())) {
                  onDeath(v, false, chars, day);
               }
            }
         } else {
            it.remove();
            PLAYER_HIT.remove(en.getKey());
         }
      }

      LIVE.values().removeIf(l -> (l.dead || now - l.lastSeen > 30000000000L) && !l.id.equals(talkingWith));
      MOOD_CACHE.keySet().removeIf(id -> !LIVE.containsKey(id));
      MobEmotes.forget(LIVE.keySet());
      LAST_POS.keySet().removeIf(id -> !LIVE.containsKey(id));

      for (LivingEntity h : hostiles) {
         HOSTILES_SEEN.put(h.getUUID(), h);
      }

      Iterator<LivingEntity> hostileIt = HOSTILES_SEEN.values().iterator();

      while (hostileIt.hasNext()) {
         LivingEntity h = hostileIt.next();
         boolean killed = h.isDeadOrDying() || h.isRemoved() && h.getRemovalReason() == RemovalReason.KILLED;
         if (killed) {
            hostileIt.remove();
            onEnemyDefeated(h, chars);
         } else if (h.isRemoved() || h.distanceToSqr(player) > range * range * 2.0 || !isHostile(h)) {
            hostileIt.remove();
         }
      }

      for (int i = 0; i < chars.size(); i++) {
         for (int j = i + 1; j < chars.size(); j++) {
            LivingEntity a = chars.get(i);
            LivingEntity b = chars.get(j);
            if (!(a.distanceToSqr(b) > 64.0)) {
               String key = pair(a.getUUID(), b.getUUID());
               float t = TOGETHER.merge(key, 0.5F, Float::sum);
               if (t >= 40.0F && !state(a).known.containsKey(b.getUUID().toString())) {
                  introduce(a, b);
               }
            }
         }
      }

      List<LivingEntity> friendly = new ArrayList<>();

      for (LivingEntity e : chars) {
         if (isFriendly(e)) {
            friendly.add(e);
         }
      }

      if (c.reactions) {
         reactions(mc, friendly, hostiles, now, day);
      }

      if (c.emotes) {
         ambientEmotes(mc, friendly, now);
      }

      if (c.chatter && c.chatterFrequency > 0.0F) {
         chatter(friendly, now);
      }
   }

   private static String pair(UUID a, UUID b) {
      return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
   }

   private static void introduce(LivingEntity a, LivingEntity b) {
      SocialState sa = state(a);
      SocialState sb = state(b);
      sa.know(b.getUUID().toString(), persona(b).name());
      sb.know(a.getUUID().toString(), persona(a).name());
      if (!sa.affinity.containsKey(b.getUUID().toString())) {
         sa.addAffinity(b.getUUID().toString(), affinityStart(a, b));
      }

      if (!sb.affinity.containsKey(a.getUUID().toString())) {
         sb.addAffinity(a.getUUID().toString(), affinityStart(b, a));
      }

      store.markDirty();
   }

   private static int affinityStart(LivingEntity a, LivingEntity b) {
      Persona pa = persona(a);
      Persona pb = persona(b);
      int v = Math.round((pa.kindness() - 0.4F) * 20.0F);
      if (pa.likedBiome().equals(pb.likedBiome())) {
         v += 8;
      }

      if (pa.favorite().equals(pb.favorite())) {
         v += 10;
      }

      if (pa.archetype() == Persona.Archetype.GRUMPY && pb.archetype() == Persona.Archetype.CHEERFUL) {
         v -= 6;
      }

      return v + new Random(a.getUUID().getLeastSignificantBits() ^ b.getUUID().getMostSignificantBits()).nextInt(11) - 5;
   }

   private static void onHurt(LivingEntity e, SocialEngine.Live l, List<LivingEntity> hostiles, long day) {
      Minecraft mc = Minecraft.getInstance();
      Player p = mc.player;
      long now = System.nanoTime();
      l.hurtAt = now;
      Long hitAt = PLAYER_HIT.get(e.getUUID());
      String biome = biome(mc.level, e.blockPosition());
      if (hitAt != null && now - hitAt < 1500000000L && p != null) {
         String pid = p.getUUID().toString();
         SocialState s = state(e);
         s.remember(new SocialState.Memory(day, "player_hit_me", pid, p.getGameProfile().name(), "", biome));
         s.addAffinity(pid, -15);
         store.markDirty();
         if (isFriendly(e)) {
            sayTopic(e, "hurt.player", null, p.getUUID());
         }

         String victim = persona(e).name();

         for (SocialEngine.Live o : LIVE.values()) {
            if (o != l && o.entity != null && o.entity.isAlive() && !(o.entity.distanceToSqr(e) > 256.0)) {
               SocialState os = state(o.entity);
               os.remember(new SocialState.Memory(day, "player_hit_other", pid, p.getGameProfile().name(), victim, biome));
               int toVictim = os.affinityOf(e.getUUID().toString());
               os.addAffinity(pid, toVictim >= 30 ? -8 : -3);
            }
         }
      } else {
         LivingEntity attacker = nearestHostile(e, 5.0);
         if (attacker != null) {
            SocialState s = state(e);
            String mob = attacker.getName().getString();
            s.remember(new SocialState.Memory(day, "attacked_by", "", "", mob, biome));
            store.markDirty();
            l.lastAttacker = attacker.getUUID();
            if (isFriendly(e) && now > l.enemyCooldownUntil) {
               l.enemyCooldownUntil = now + 5000000000L;
               sayTopic(e, persona(e).bravery() > 0.55F ? "hurt.monster" : "enemy.flee", Map.of("mob", mob), attacker.getUUID());
            }
         }
      }
   }

   private static void onDeath(LivingEntity dead, boolean character, List<LivingEntity> chars, long day) {
      Minecraft mc = Minecraft.getInstance();
      Player p = mc.player;
      long now = System.nanoTime();
      Long hitAt = PLAYER_HIT.get(dead.getUUID());
      boolean byPlayer = hitAt != null && now - hitAt < 8000000000L && p != null;
      String name = character ? persona(dead).name() : dead.getName().getString();
      String deadId = dead.getUUID().toString();
      String biome = biome(mc.level, dead.blockPosition());

      for (LivingEntity w : chars) {
         if (w != dead && w.isAlive() && !(w.distanceToSqr(dead) > 256.0)) {
            SocialState s = state(w);
            boolean knew = character && (s.known.containsKey(deadId) || s.affinityOf(deadId) > 10);
            if (byPlayer) {
               String pid = p.getUUID().toString();
               s.remember(new SocialState.Memory(day, "player_killed", pid, p.getGameProfile().name(), name, biome));
               s.addAffinity(pid, knew ? -25 : (character ? -8 : -2));
            }

            if (character) {
               s.remember(new SocialState.Memory(day, knew ? "friend_died" : "saw_death", deadId, name, "", biome));
               if (isFriendly(w) && (knew || RNG.nextInt(3) == 0)) {
                  sayTopic(w, knew ? "death.friend" : "death.saw", Map.of("other", name), dead.getUUID());
               }
            }
         }
      }

      store.markDirty();
   }

   private static void onEnemyDefeated(LivingEntity enemy, List<LivingEntity> chars) {
      if (cfg().reactions || cfg().emotes) {
         String mob = enemy.getName().getString();
         boolean spoke = false;
         List<LivingEntity> near = new ArrayList<>();

         for (LivingEntity w : chars) {
            if (w.isAlive() && isFriendly(w) && w.distanceToSqr(enemy) <= 256.0) {
               near.add(w);
            }
         }

         Collections.shuffle(near, RNG);

         for (LivingEntity w : near) {
            if (!spoke
               && cfg().reactions
               && !SpeechBubbles.speaking(w.getUUID())
               && !w.getUUID().equals(talkingWith)
               && RNG.nextFloat() < 0.4F + 0.5F * persona(w).bravery()) {
               sayTopic(w, "enemy.defeated", Map.of("mob", mob), enemy.getUUID());
               spoke = true;
            } else if (cfg().emotes && RNG.nextFloat() < 0.6F) {
               String ctx = persona(w).archetype() == Persona.Archetype.SHY ? "clap" : (RNG.nextBoolean() ? "victory" : "happy");
               if (!MobEmotes.play(w, ctx, 3.0F, 3)) {
                  MobEmotes.play(w, "happy", 3.0F, 3);
               }
            }
         }
      }
   }

   private static void ambientEmotes(Minecraft mc, List<LivingEntity> friendly, long now) {
      ModConfig.Social c = cfg();
      ClientLevel level = mc.level;

      for (LivingEntity e : friendly) {
         UUID id = e.getUUID();
         Vec3 pos = e.position();
         Vec3 last = LAST_POS.put(id, pos);
         boolean still = last != null && last.distanceToSqr(pos) < 0.0025000000000000005 && !e.isInWater() && !e.isPassenger();
         Vec3 music = c.danceToMusic ? MusicTracker.near(pos, 12.0) : null;
         MobEmotes.Active cur = MobEmotes.active(e);
         if (cur != null) {
            if (music != null) {
               MobEmotes.extend(e, "dance", 2.5F);
            }
         } else if (still
            && !id.equals(talkingWith)
            && !SpeechBubbles.speaking(id)
            && MobEmotes.rested(id)
            && (music == null || !MobEmotes.play(e, "dance", 4.0F, 2))
            && c.idleEmotes
            && !inConversation(id)
            && !(RNG.nextFloat() > 0.012F)) {
            List<String> opts = new ArrayList<>();
            Persona p = persona(e);
            String b = biome(level, e.blockPosition());
            String w = weather(level, b);
            String tod = timeOfDay(level);
            switch (mood(e)) {
               case HAPPY:
                  opts.add("happy");
                  opts.add("idle");
                  if (p.archetype() == Persona.Archetype.CHEERFUL) {
                     opts.add("dance");
                  }
                  break;
               case SAD:
                  opts.add("sad");
                  opts.add("sit");
                  break;
               case SCARED:
                  opts.add("scared");
                  break;
               case ANGRY:
                  opts.add("angry");
                  break;
               case TIRED:
                  if (tod.equals("night")) {
                     opts.add("sleep");
                  }

                  opts.add("sit");
                  opts.add("yawn");
                  break;
               default:
                  opts.add("idle");
                  opts.add("sit");
                  if (p.curiosity() > 0.6F) {
                     opts.add("think");
                  }
            }

            if (w.equals("snow") || b.equals("snowy")) {
               opts.add(0, "cold");
            }

            if (w.equals("rain") && !p.likesRain()) {
               opts.add(0, "rain");
            }

            for (String ctx : opts) {
               float secs = ctx.equals("sleep") ? 20.0F + RNG.nextFloat() * 25.0F : 6.0F + RNG.nextFloat() * 9.0F;
               if (MobEmotes.play(e, ctx, secs, 0)) {
                  break;
               }
            }
         }
      }
   }

   static LivingEntity nearestHostile(LivingEntity e, double max) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null) {
         return null;
      }

      LivingEntity best = null;
      double bestD = max * max;

      for (Entity en : mc.level.entitiesForRendering()) {
         if (en instanceof LivingEntity le && le != e && isHostile(le)) {
            double d = le.distanceToSqr(e);
            if (d < bestD) {
               bestD = d;
               best = le;
            }
         }
      }

      return best;
   }

   private static void reactions(Minecraft mc, List<LivingEntity> friendly, List<LivingEntity> hostiles, long now, long day) {
      Player player = mc.player;
      ClientLevel level = mc.level;

      for (LivingEntity e : friendly) {
         SocialEngine.Live l = live(e);
         if (now >= l.enemyCooldownUntil && !SpeechBubbles.speaking(e.getUUID()) && !e.getUUID().equals(talkingWith)) {
            LivingEntity enemy = null;
            double bestD = 100.0;

            for (LivingEntity h : hostiles) {
               double d = h.distanceToSqr(e);
               if (d < bestD) {
                  bestD = d;
                  enemy = h;
               }
            }

            if (enemy != null) {
               String mob = enemy.getName().getString();
               boolean hurt = l.hurtAt != 0L && now - l.hurtAt < 3000000000L;
               boolean attacking = e instanceof Mob m && m.isAggressive() || e.isSwinging();
               String topic;
               if (attacking) {
                  topic = RNG.nextInt(4) == 0 ? "enemy.taunt" : "enemy.attack";
               } else if (hurt && persona(e).bravery() < 0.55F) {
                  topic = "enemy.flee";
               } else {
                  if (enemy.getUUID().equals(l.warnedAbout)) {
                     continue;
                  }

                  topic = "enemy.warn";
               }

               l.warnedAbout = enemy.getUUID();
               l.enemyCooldownUntil = now + 6000000000L;
               sayTopic(e, topic, Map.of("mob", mob), enemy.getUUID());
            }
         }
      }

      for (LivingEntity e : friendly) {
         SocialEngine.Live l = live(e);
         if (now >= l.greetCooldownUntil && !(e.distanceToSqr(player) > 25.0) && !SpeechBubbles.speaking(e.getUUID()) && !e.getUUID().equals(talkingWith)) {
            l.greetCooldownUntil = now + 300000000000L;
            if (RNG.nextFloat() < persona(e).chattiness() * 0.6F) {
               sayTopic(e, "player.near", null, player.getUUID());
            }
         }
      }

      String b = biome(level, player.blockPosition());
      String w = weather(level, b);
      String t = timeOfDay(level);
      String event = null;
      if (lastWeather != null && !w.equals(lastWeather)) {
         event = !w.equals("rain") && !w.equals("snow") ? (w.equals("thunder") ? "weather.start.thunder" : "weather.stop") : "weather.start.rain";
      } else if (lastTime != null && !t.equals(lastTime) && (t.equals("morning") || t.equals("night"))) {
         event = "time." + t;
      }

      lastWeather = w;
      lastTime = t;
      if (event != null && !friendly.isEmpty()) {
         LivingEntity e = friendly.get(RNG.nextInt(friendly.size()));
         if (!SpeechBubbles.speaking(e.getUUID())) {
            sayTopic(e, event, null, null);
         }
      }
   }

   private static void chatter(List<LivingEntity> friendly, long now) {
      float freq = cfg().chatterFrequency;
      if (friendly.size() >= 2 && now - lastConversation >= (long)(8.0E9 / freq)) {
         List<LivingEntity> free = new ArrayList<>();

         for (LivingEntity e : friendly) {
            SocialEngine.Live l = live(e);
            if (now >= l.chatCooldownUntil && !SpeechBubbles.speaking(e.getUUID()) && !e.getUUID().equals(talkingWith) && !inConversation(e.getUUID())) {
               free.add(e);
            }
         }

         Collections.shuffle(free, RNG);

         for (LivingEntity a : free) {
            if (!(RNG.nextFloat() > 0.3F * persona(a).chattiness() * freq)) {
               LivingEntity partner = null;

               for (LivingEntity b : free) {
                  if (b != a && b.distanceToSqr(a) <= 36.0) {
                     partner = b;
                     break;
                  }
               }

               if (partner != null) {
                  startConversation(a, partner, now);
                  return;
               }
            }
         }
      }
   }

   private static boolean inConversation(UUID id) {
      for (SocialEngine.Playing pl : PLAYING) {
         for (SocialEngine.Line ln : pl.lines) {
            if (ln.speaker.equals(id)) {
               return true;
            }
         }
      }

      return false;
   }

   public static boolean startConversation(LivingEntity a, LivingEntity b, long now) {
      if (a != null && b != null) {
         Talk.World w = world(a);
         List<Talk.Utterance> lines = Talk.conversation(dialogue, speaker(a), speaker(b), w, RNG);
         List<SocialEngine.Line> play = new ArrayList<>();

         for (Talk.Utterance u : lines) {
            LivingEntity s = u.speaker() == 0 ? a : b;
            LivingEntity o = u.speaker() == 0 ? b : a;
            play.add(new SocialEngine.Line(s.getUUID(), o.getUUID(), u.text(), u.topic()));
         }

         PLAYING.add(new SocialEngine.Playing(play));
         lastConversation = now;
         long cool = (long)(4.0E10 + RNG.nextInt(40) * 1.0E9);
         live(a).chatCooldownUntil = now + cool;
         live(b).chatCooldownUntil = now + cool;
         introduce(a, b);
         SocialState sa = state(a);
         SocialState sb = state(b);
         long day = day(Minecraft.getInstance().level);
         sa.addAffinity(b.getUUID().toString(), 1);
         sb.addAffinity(a.getUUID().toString(), 1);
         sa.remember(new SocialState.Memory(day, "chatted", b.getUUID().toString(), persona(b).name(), "", w.biome()));
         sb.remember(new SocialState.Memory(day, "chatted", a.getUUID().toString(), persona(a).name(), "", w.biome()));
         store.markDirty();
         return true;
      } else {
         return false;
      }
   }

   public static int nearbyCount() {
      int n = 0;

      for (SocialEngine.Live l : LIVE.values()) {
         if (!l.dead && l.entity != null && l.entity.isAlive()) {
            n++;
         }
      }

      return n;
   }

   public static Dialogue.Mood moodOf(LivingEntity e) {
      return mood(e);
   }

   private record Line(UUID speaker, UUID to, String text, String topic) {
   }

   static final class Live {
      final UUID id;
      LivingEntity entity;
      String type;
      Persona persona;
      Map<String, List<String>> lines;
      float lastHealth = -1.0F;
      boolean dead;
      long lastSeen;
      long chatCooldownUntil;
      long greetCooldownUntil;
      long enemyCooldownUntil;
      long hurtAt;
      UUID warnedAbout;
      UUID lastAttacker;

      Live(UUID id) {
         this.id = id;
      }
   }

   private static final class Playing {
      final List<SocialEngine.Line> lines;
      int next;
      long nextAt;

      Playing(List<SocialEngine.Line> lines) {
         this.lines = lines;
      }
   }
}
