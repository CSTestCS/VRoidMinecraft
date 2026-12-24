package net.vroidmodel.core.social;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class EmoteContexts {
   public static final Map<String, List<String>> DEFAULTS = new LinkedHashMap<>();

   private EmoteContexts() {
   }

   private static void d(String ctx, String... names) {
      DEFAULTS.put(ctx, List.of(names));
   }

   public static List<String> names(String context, Map<String, List<String>> custom) {
      List<String> out = new ArrayList<>();
      String c = context.toLowerCase(Locale.ROOT);
      if (custom != null) {
         List<String> l = custom.get(c);
         if (l != null) {
            out.addAll(l);
         }
      }

      List<String> d = DEFAULTS.get(c);
      if (d != null) {
         for (String n : d) {
            if (!out.contains(n)) {
               out.add(n);
            }
         }
      }

      return out;
   }

   public static String forTopic(String topic, Dialogue.Mood mood, Persona.Archetype archetype) {
      if (topic == null) {
         return null;
      }

      String t = topic.toLowerCase(Locale.ROOT);
      if (!t.startsWith("greet") && !t.equals("player.near") && !t.startsWith("meet.")) {
         if (t.startsWith("bye")) {
            return "bye";
         }

         if (t.equals("compliment.reply")) {
            return mood == Dialogue.Mood.ANGRY ? null : (archetype == Persona.Archetype.SHY ? "happy" : "laugh");
         }

         if (t.equals("insult.reply")) {
            return archetype == Persona.Archetype.SHY ? "sad" : "angry";
         }

         if (t.equals("unknown")) {
            return "shrug";
         }

         if (t.equals("react.agree")) {
            return "nod";
         }

         if (t.equals("react.disagree")) {
            return "shake";
         }

         if (t.equals("memory.react.bad") || t.equals("death.saw")) {
            return "shocked";
         }

         if (t.equals("memory.react.good")) {
            return "happy";
         }

         if (t.startsWith("grief.tell") || t.equals("death.friend") || t.equals("memory.recall.friend_died")) {
            return "sad";
         }

         if (t.equals("grief.comfort")) {
            return "comfort";
         }

         if (t.equals("enemy.warn")) {
            return "point";
         }

         if (t.equals("enemy.attack")) {
            return "fight";
         }

         if (t.equals("enemy.taunt")) {
            return "taunt";
         }

         if (t.equals("enemy.flee")) {
            return "scared";
         }

         if (t.equals("enemy.defeated")) {
            return "victory";
         }

         if (t.startsWith("hurt.")) {
            return "hurt";
         }

         if (t.equals("gift.thanks")) {
            return "thank";
         }

         if (t.equals("weather.start.thunder") || t.equals("weather.thunder")) {
            return "scared";
         }

         if (t.equals("weather.snow")) {
            return "cold";
         }

         if (t.equals("weather.rain.dislike") || t.equals("weather.start.rain")) {
            return "rain";
         }

         if (t.equals("time.night")) {
            return "yawn";
         }

         if (t.equals("time.morning")) {
            return "yawn";
         }

         if (t.equals("chat.q") || t.equals("opinion.ask") || t.equals("gossip.ask")) {
            return "think";
         }

         if (t.equals("chat.react") && mood == Dialogue.Mood.HAPPY) {
            return "laugh";
         }

         if (!t.equals("howareyou") && !t.equals("self")) {
            return null;
         }

         return switch (mood) {
            case HAPPY -> "happy";
            case SAD -> "sad";
            case ANGRY -> "angry";
            case SCARED -> "scared";
            case TIRED -> "yawn";
            default -> null;
         };
      } else if (archetype == Persona.Archetype.WISE) {
         return "bow";
      } else {
         return archetype == Persona.Archetype.BRAVE ? "salute" : "greet";
      }
   }

   static {
      d("talk", "talk", "talking", "speak", "speaking", "chat", "conversation", "explain");
      d("greet", "wave", "waving", "greet", "greeting", "hello", "hi");
      d("bye", "wave", "waving", "bye", "goodbye", "farewell");
      d("bow", "bow", "bowing", "curtsy");
      d("salute", "salute", "saluting");
      d("dance", "dance", "dancing", "groove", "boogie");
      d("laugh", "laugh", "laughing", "giggle", "chuckle");
      d("happy", "cheer", "cheering", "happy", "celebrate", "joy", "clap");
      d("clap", "clap", "clapping", "applause");
      d("victory", "victory", "fist pump", "cheer", "celebrate", "triumph");
      d("sad", "cry", "crying", "sad", "sob", "mourn", "upset");
      d("comfort", "comfort", "hug", "pat", "console");
      d("angry", "angry", "shake fist", "stomp", "mad", "rage", "annoyed");
      d("scared", "scared", "cower", "afraid", "terrified", "fear", "flinch");
      d("shocked", "shocked", "surprised", "gasp", "shock", "startled");
      d("point", "point", "pointing", "look over there");
      d("fight", "punch", "fight", "attack", "boxing", "kick", "swing");
      d("taunt", "taunt", "provoke", "come at me");
      d("think", "think", "thinking", "ponder", "wonder", "hmm");
      d("nod", "nod", "nodding", "yes", "agree");
      d("shake", "shake head", "head shake", "no", "disagree");
      d("shrug", "shrug", "shrugging", "confused", "huh");
      d("thank", "thank", "thankful", "grateful", "bow");
      d("yawn", "yawn", "yawning", "stretch", "tired", "sleepy");
      d("sleep", "sleep", "sleeping", "lie down", "lying", "nap");
      d("sit", "sit", "sitting", "sit down", "seated");
      d("idle", "idle", "look around", "bored", "stretch", "fidget");
      d("cold", "shiver", "shivering", "cold", "freezing");
      d("rain", "cover", "shelter", "rain");
      d("hurt", "hurt", "pain", "hit reaction", "stagger", "ouch");
   }
}
