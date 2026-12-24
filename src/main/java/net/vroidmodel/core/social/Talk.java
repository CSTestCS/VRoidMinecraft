package net.vroidmodel.core.social;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.Map.Entry;

public final class Talk {
   private static final ThreadLocal<String> LAST_TOPIC = ThreadLocal.withInitial(() -> "chat");
   public static final int FRIEND = 30;
   public static final int DISLIKED = -20;
   public static final List<String> TOPICS = List.of(
      "greet", "howareyou", "self", "place", "weather", "memories", "others", "compliment", "insult", "smalltalk", "name", "bye", "unknown"
   );
   private static final Set<String> BAD = Set.of("player_hit_me", "player_killed", "player_hit_other", "attacked_by", "saw_death");

   private Talk() {
   }

   public static String lastTopic() {
      return LAST_TOPIC.get();
   }

   public static String relation(SocialState s, String otherId) {
      int a = s.affinityOf(otherId);
      if (a >= 30) {
         return "friend";
      } else if (a <= -20) {
         return "disliked";
      } else {
         return !s.known.containsKey(otherId) && !s.lastTalk.containsKey(otherId) && a == 0 ? "stranger" : "known";
      }
   }

   static Map<String, String> vars(Talk.Speaker sp, Talk.World w) {
      Map<String, String> v = Dialogue.varsFor(sp.persona());
      v.put("biome", Dialogue.biomeWord(w.biome()));
      v.put("weather", w.weather());
      v.put("time", w.time());
      if (w.playerName() != null) {
         v.put("player", w.playerName());
      }

      return v;
   }

   private static String say(Dialogue d, String topic, Talk.Speaker sp, String relation, Map<String, String> v, Random r) {
      LAST_TOPIC.set(topic);
      String s = d.say(topic, sp.persona(), sp.mood(), relation, v, r, sp.extraLines());
      return s != null ? s : "...";
   }

   public static Talk.Intent parse(String text, Collection<String> knownNames, String selfName) {
      String t = " " + text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9' ]", " ").replaceAll("\\s+", " ") + " ";

      for (String n : knownNames) {
         if (n != null && !n.isBlank() && !n.equalsIgnoreCase(selfName) && t.contains(" " + n.toLowerCase(Locale.ROOT) + " ")) {
            return new Talk.Intent("others", n);
         }
      }

      if (has(t, "bye", "goodbye", "see you", "see ya", "farewell", "later", "gotta go", "good night")) {
         return new Talk.Intent("bye", null);
      } else if (has(t, "stupid", "dumb", "ugly", "hate you", "idiot", "smell", "useless", "annoying", "shut up", "go away", "boring", "weird")) {
         return new Talk.Intent("insult", null);
      } else if (has(t, "weather", "rain", "storm", "thunder", "sunny", "snow", "cold", "hot", "sky", "cloud")) {
         return new Talk.Intent("weather", null);
      } else if (has(
         t,
         "love you",
         "like you",
         "cute",
         "pretty",
         "beautiful",
         "great",
         "awesome",
         "amazing",
         "nice",
         "cool",
         "thank",
         "best",
         "kind",
         "lovely",
         "sweet",
         "adorable"
      )) {
         return new Talk.Intent("compliment", null);
      } else if (has(t, "your name", "who are you", "what are you called", "call you", "whats your name", "what's your name")) {
         return new Talk.Intent("name", null);
      } else if (has(
         t,
         "how are you",
         "how are u",
         "how do you feel",
         "feeling",
         "you ok",
         "you okay",
         "how's it going",
         "hows it going",
         "what's up",
         "whats up",
         "how have you been"
      )) {
         return new Talk.Intent("howareyou", null);
      } else if (has(t, "remember", "memory", "memories", "what happened", "did i", "what did", "recall", "forget", "forgot")) {
         return new Talk.Intent("memories", null);
      } else if (has(t, "who else", "friends", "friend", "others", "anyone", "know anybody", "neighbors", "neighbours", "someone")) {
         return new Talk.Intent("others", null);
      } else if (has(
         t,
         "this place",
         "here",
         "where",
         "biome",
         "around",
         "live",
         "home",
         "area",
         "land",
         "forest",
         "desert",
         "ocean",
         "jungle",
         "swamp",
         "plains",
         "mountain"
      )) {
         return new Talk.Intent("place", null);
      } else if (has(t, "about you", "yourself", "you like", "favorite", "favourite", "hobby", "what do you do", "tell me about", "your day", "enjoy")) {
         return new Talk.Intent("self", null);
      } else if (has(t, " hi ", " hello", " hey", " howdy", "greetings", " yo ", "good morning", "good evening", "hiya", "heya")) {
         return new Talk.Intent("greet", null);
      } else {
         return has(t, "?", " what ", " why ", " how ", " do you ", " are you ", " can you ", " tell me ")
            ? new Talk.Intent("smalltalk", null)
            : new Talk.Intent("unknown", null);
      }
   }

   private static boolean has(String t, String... keys) {
      for (String k : keys) {
         String key = k.trim();
         if (!key.isEmpty()) {
            if (!Character.isLetterOrDigit(key.charAt(0))) {
               if (t.contains(key)) {
                  return true;
               }
            } else {
               for (int i = t.indexOf(key); i >= 0; i = t.indexOf(key, i + 1)) {
                  if (i == 0 || !Character.isLetterOrDigit(t.charAt(i - 1))) {
                     return true;
                  }
               }
            }
         }
      }

      return false;
   }

   public static String reply(Dialogue d, Talk.Speaker npc, Talk.World w, String topic, String target, Random r) {
      SocialState s = npc.state();
      String rel = w.playerId() != null ? relation(s, w.playerId()) : "stranger";
      Map<String, String> v = vars(npc, w);
      switch (topic) {
         case "greet": {
            boolean met = w.playerId() != null && s.lastTalk.containsKey(w.playerId());
            String t = !met ? "greet.first" : (rel.equals("friend") ? "greet.friend" : (rel.equals("disliked") ? "greet.disliked" : "greet.known"));
            return say(d, t, npc, rel, v, r);
         }
         case "bye":
            return say(d, rel.equals("friend") ? "bye.friend" : "bye", npc, rel, v, r);
         case "place": {
            String t = w.biome().equals(npc.persona().likedBiome())
               ? "biome.like"
               : (w.biome().equals(npc.persona().dislikedBiome()) ? "biome.dislike" : "biome." + w.biome());
            return say(d, t, npc, rel, v, r);
         }
         case "weather":
            return say(d, weatherTopic(npc.persona(), w), npc, rel, v, r);
         case "memories":
            SocialState.Memory m = null;
            if (w.playerId() != null) {
               for (int i = s.memories.size() - 1; i >= 0 && m == null; i--) {
                  SocialState.Memory x = s.memories.get(i);
                  if (x.who.equals(w.playerId()) && x.kind.startsWith("player_")) {
                     m = x;
                  }
               }
            }

            if (m == null && !s.memories.isEmpty()) {
               m = s.memories.get(r.nextInt(s.memories.size()));
            }

            if (m == null) {
               return say(d, "memory.none", npc, rel, v, r);
            }

            memoryVars(m, w, v);
            return say(d, "memory.recall." + m.kind, npc, rel, v, r);
         case "others":
            String id = null;
            String name = target;
            if (target != null) {
               for (Entry<String, String> e : s.known.entrySet()) {
                  if (e.getValue().equalsIgnoreCase(target)) {
                     id = e.getKey();
                     name = e.getValue();
                  }
               }
            } else if (!s.known.isEmpty()) {
               List<Entry<String, String>> ks = new ArrayList<>(s.known.entrySet());
               Entry<String, String> e = ks.get(r.nextInt(ks.size()));
               id = e.getKey();
               name = e.getValue();
            }

            if (name != null && !name.isBlank()) {
               v.put("other", name);
               if (id == null) {
                  return say(d, "opinion.unknown", npc, rel, v, r);
               }

               boolean dead = false;

               for (SocialState.Memory x : s.memories) {
                  if (x.kind.equals("friend_died") && x.who.equals(id)) {
                     dead = true;
                  }
               }

               if (dead) {
                  return say(d, "opinion.gone", npc, rel, v, r);
               }

               int a = s.affinityOf(id);
               return say(d, a >= 15 ? "opinion.like" : (a <= -10 ? "opinion.dislike" : "opinion.neutral"), npc, rel, v, r);
            }

            return say(d, "opinion.nobody", npc, rel, v, r);
         case "compliment":
            return say(d, "compliment.reply", npc, rel, v, r);
         case "insult":
            return say(d, "insult.reply", npc, rel, v, r);
         default:
            return say(d, topic, npc, rel, v, r);
      }
   }

   static String weatherTopic(Persona p, Talk.World w) {
      return switch (w.weather()) {
         case "rain" -> p.likesRain() ? "weather.rain.like" : "weather.rain.dislike";
         case "thunder" -> "weather.thunder";
         case "snow" -> "weather.snow";
         default -> "weather.clear." + w.time();
      };
   }

   static void memoryVars(SocialState.Memory m, Talk.World w, Map<String, String> v) {
      v.put("ago", Dialogue.ago(m.day, w.day()));
      if (!m.whoName.isEmpty()) {
         if (!m.kind.startsWith("player_") && !m.kind.equals("talked_player")) {
            v.put("other", m.whoName);
         } else {
            v.put("player", m.whoName);
         }
      }

      if (!m.what.isEmpty()) {
         v.put("mob", m.what);
         v.put("item", m.what);
         v.put("victim", m.what);
      }

      if (!m.where.isEmpty()) {
         v.put("place", Dialogue.biomeWord(m.where));
      }
   }

   public static List<Talk.Utterance> conversation(Dialogue d, Talk.Speaker a, Talk.Speaker b, Talk.World w, Random r) {
      List<Talk.Utterance> out = new ArrayList<>();
      String relAB = relation(a.state(), b.id());
      String relBA = relation(b.state(), a.id());
      Map<String, String> va = vars(a, w);
      Map<String, String> vb = vars(b, w);
      va.put("other", b.persona().name());
      vb.put("other", a.persona().name());
      if (relAB.equals("stranger") && !a.state().known.containsKey(b.id())) {
         out.add(new Talk.Utterance(0, say(d, "meet.hello", a, relAB, va, r)));
         out.add(new Talk.Utterance(1, say(d, "meet.reply", b, relBA, vb, r)));
         return out;
      }

      SocialState.Memory grief = recent(a.state(), w.day(), 3, "friend_died");
      SocialState.Memory story = null;

      for (int i = a.state().memories.size() - 1; i >= 0; i--) {
         SocialState.Memory m = a.state().memories.get(i);
         if (w.day() - m.day <= 6L && !m.kind.equals("chatted") && !m.kind.equals("friend_died") && !m.who.equals(b.id())) {
            story = m;
            break;
         }
      }

      String third = null;
      String thirdId = null;

      for (Entry<String, String> e : a.state().known.entrySet()) {
         if (!e.getKey().equals(b.id()) && !e.getValue().isBlank() && (r.nextInt(3) == 0 || third == null)) {
            thirdId = e.getKey();
            third = e.getValue();
         }
      }

      boolean aboutPlayer = w.playerId() != null && (a.state().lastTalk.containsKey(w.playerId()) || a.state().affinity.containsKey(w.playerId()));
      String[] themes = new String[]{"mundane", "weather", "biome", "memory", "grief", "gossip", "opinion"};
      float[] weight = new float[]{
         3.0F,
         "clear".equals(w.weather()) ? 1.2F : 3.0F,
         1.5F,
         story != null ? 3.0F : 0.0F,
         grief != null ? 5.0F : 0.0F,
         aboutPlayer ? 1.8F : 0.0F,
         third != null ? 1.2F : 0.0F
      };
      float total = 0.0F;

      for (float x : weight) {
         total += x;
      }

      float roll = r.nextFloat() * total;
      String theme = "mundane";

      for (int i = 0; i < themes.length; i++) {
         roll -= weight[i];
         if (roll <= 0.0F) {
            theme = themes[i];
            break;
         }
      }

      switch (theme) {
         case "weather": {
            String t = weatherTopic(a.persona(), w);
            out.add(new Talk.Utterance(0, say(d, t, a, relAB, va, r)));
            boolean aLikes = !t.endsWith(".dislike") && !t.equals("weather.thunder");
            boolean bLikes = !weatherTopic(b.persona(), w).endsWith(".dislike") && !"thunder".equals(w.weather());
            out.add(new Talk.Utterance(1, say(d, aLikes == bLikes ? "react.agree" : "react.disagree", b, relBA, vb, r)));
            break;
         }
         case "biome": {
            String t = w.biome().equals(a.persona().likedBiome())
               ? "biome.like"
               : (w.biome().equals(a.persona().dislikedBiome()) ? "biome.dislike" : "biome." + w.biome());
            out.add(new Talk.Utterance(0, say(d, t, a, relAB, va, r)));
            String reply = w.biome().equals(b.persona().likedBiome())
               ? (t.equals("biome.dislike") ? "react.disagree" : "react.agree")
               : (w.biome().equals(b.persona().dislikedBiome()) ? (t.equals("biome.like") ? "react.disagree" : "react.agree") : "react.neutral");
            out.add(new Talk.Utterance(1, say(d, reply, b, relBA, vb, r)));
            break;
         }
         case "memory":
            memoryVars(story, w, va);
            memoryVars(story, w, vb);
            out.add(new Talk.Utterance(0, say(d, "memory.tell." + story.kind, a, relAB, va, r)));
            out.add(new Talk.Utterance(1, say(d, BAD.contains(story.kind) ? "memory.react.bad" : "memory.react.good", b, relBA, vb, r)));
            if (r.nextBoolean()) {
               out.add(new Talk.Utterance(0, say(d, "chat.react", a, relAB, va, r)));
            }
            break;
         case "grief":
            va.put("other", grief.whoName);
            vb.put("lost", grief.whoName);
            va.put("lost", grief.whoName);
            out.add(new Talk.Utterance(0, say(d, "grief.tell", a, relAB, va, r)));
            out.add(new Talk.Utterance(1, say(d, b.persona().kindness() > 0.4F ? "grief.comfort" : "grief.awkward", b, relBA, vb, r)));
            break;
         case "gossip": {
            out.add(new Talk.Utterance(0, say(d, "gossip.ask", a, relAB, va, r)));
            int aff = b.state().affinityOf(w.playerId());
            boolean bKnows = b.state().lastTalk.containsKey(w.playerId()) || b.state().affinity.containsKey(w.playerId());
            String t = !bKnows ? "gossip.player.unknown" : (aff >= 15 ? "gossip.player.good" : (aff <= -10 ? "gossip.player.bad" : "gossip.player.neutral"));
            out.add(new Talk.Utterance(1, say(d, t, b, relBA, vb, r)));
            if (r.nextBoolean()) {
               out.add(new Talk.Utterance(0, say(d, "chat.react", a, relAB, va, r)));
            }
            break;
         }
         case "opinion":
            va.put("third", third);
            out.add(new Talk.Utterance(0, say(d, "opinion.ask", a, relAB, va, r)));
            Map<String, String> vb2 = new HashMap<>(vb);
            vb2.put("other", third);
            String t;
            if (!b.state().known.containsKey(thirdId)) {
               t = "opinion.unknown";
            } else {
               int aff = b.state().affinityOf(thirdId);
               t = aff >= 15 ? "opinion.like" : (aff <= -10 ? "opinion.dislike" : "opinion.neutral");
            }

            out.add(new Talk.Utterance(1, say(d, t, b, relBA, vb2, r)));
            break;
         default:
            out.add(new Talk.Utterance(0, say(d, "chat.q", a, relAB, va, r)));
            out.add(new Talk.Utterance(1, say(d, "chat.a", b, relBA, vb, r)));
            if (r.nextFloat() < 0.6F) {
               out.add(new Talk.Utterance(0, say(d, "chat.react", a, relAB, va, r)));
            }
      }

      return out;
   }

   private static SocialState.Memory recent(SocialState s, long day, int days, String kind) {
      for (int i = s.memories.size() - 1; i >= 0; i--) {
         SocialState.Memory m = s.memories.get(i);
         if (m.kind.equals(kind) && day - m.day <= days) {
            return m;
         }
      }

      return null;
   }

   public static String line(Dialogue d, Talk.Speaker sp, Talk.World w, String topic, Map<String, String> extra, Random r) {
      Map<String, String> v = vars(sp, w);
      if (extra != null) {
         v.putAll(extra);
      }

      String rel = w.playerId() != null ? relation(sp.state(), w.playerId()) : "stranger";
      LAST_TOPIC.set(topic);
      return d.say(topic, sp.persona(), sp.mood(), rel, v, r, sp.extraLines());
   }

   public record Intent(String topic, String target) {
   }

   public record Speaker(String id, Persona persona, SocialState state, Dialogue.Mood mood, Map<String, List<String>> extraLines) {
   }

   public record Utterance(int speaker, String text, String topic) {
      public Utterance(int speaker, String text) {
         this(speaker, text, Talk.LAST_TOPIC.get());
      }
   }

   public record World(long day, String biome, String weather, String time, String playerId, String playerName) {
   }
}
