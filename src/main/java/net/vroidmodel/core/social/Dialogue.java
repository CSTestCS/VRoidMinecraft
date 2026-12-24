package net.vroidmodel.core.social;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.Map.Entry;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Dialogue {
   private static final Set<String> ARCH = Set.of("cheerful", "grumpy", "shy", "brave", "curious", "dramatic", "sleepy", "wise");
   private static final Set<String> MOODS = Set.of("happy", "content", "sad", "scared", "angry", "tired");
   private static final Set<String> RELS = Set.of("friend", "known", "stranger", "disliked");
   private static final Pattern TAGS = Pattern.compile("^\\s*\\[([^\\]]*)]\\s*(.*)$", 32);
   private static final Pattern VAR = Pattern.compile("\\{([a-zA-Z]+)}");
   private final Map<String, List<Dialogue.Line>> topics = new LinkedHashMap<>();
   public final List<String> errors = new ArrayList<>();

   public static Dialogue empty() {
      return new Dialogue();
   }

   public Dialogue add(JsonObject o, int weight) {
      for (Entry<String, JsonElement> e : o.entrySet()) {
         if (e.getValue().isJsonArray()) {
            List<String> lines = new ArrayList<>();

            for (JsonElement l : e.getValue().getAsJsonArray()) {
               if (l.isJsonPrimitive()) {
                  lines.add(l.getAsString());
               }
            }

            this.add(e.getKey(), lines, weight);
         }
      }

      return this;
   }

   public Dialogue add(String topic, List<String> lines, int weight) {
      List<Dialogue.Line> list = this.topics.computeIfAbsent(topic.toLowerCase(Locale.ROOT), k -> new ArrayList<>());

      for (String raw : lines) {
         if (raw != null && !raw.isBlank()) {
            Set<String> a = new HashSet<>();
            Set<String> m = new HashSet<>();
            Set<String> r = new HashSet<>();
            String text = raw;
            Matcher t = TAGS.matcher(raw);
            if (t.matches()) {
               text = t.group(2);

               for (String tag : t.group(1).split(",")) {
                  String g = tag.trim().toLowerCase(Locale.ROOT);
                  if (ARCH.contains(g)) {
                     a.add(g);
                  } else if (MOODS.contains(g)) {
                     m.add(g);
                  } else if (RELS.contains(g)) {
                     r.add(g);
                  }
               }
            }

            list.add(new Dialogue.Line(text.trim(), a, m, r, weight));
         }
      }

      return this;
   }

   public Dialogue load(InputStream in) {
      try (in) {
         this.add(JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject(), 1);
      } catch (Exception e) {
         this.errors.add("built-in dialogue: " + e.getMessage());
      }

      return this;
   }

   public Dialogue loadFolder(Path dir) {
      if (dir != null && Files.isDirectory(dir)) {
         try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.json")) {
            List<Path> files = new ArrayList<>();

            for (Path p : ds) {
               files.add(p);
            }

            files.sort(null);

            for (Path p : files) {
               try {
                  String text = Files.readString(p, StandardCharsets.UTF_8);
                  if (!text.isEmpty() && text.charAt(0) == '\ufeff') {
                     text = text.substring(1);
                  }

                  this.add(JsonParser.parseString(text).getAsJsonObject(), 2);
               } catch (Exception e) {
                  this.errors.add("dialogue/" + p.getFileName() + ": " + e.getMessage());
               }
            }
         } catch (Exception e) {
            this.errors.add("dialogue/: " + e.getMessage());
         }

         return this;
      } else {
         return this;
      }
   }

   public boolean has(String topic) {
      return this.topics.containsKey(topic.toLowerCase(Locale.ROOT));
   }

   public int topicCount() {
      return this.topics.size();
   }

   public int lineCount() {
      int n = 0;

      for (List<Dialogue.Line> l : this.topics.values()) {
         n += l.size();
      }

      return n;
   }

   public String say(String topic, Persona p, Dialogue.Mood mood, String relation, Map<String, String> vars, Random rnd, Map<String, List<String>> extra) {
      String t = topic.toLowerCase(Locale.ROOT);

      while (true) {
         String s = this.pick(t, p, mood, relation, vars, rnd, extra);
         if (s != null) {
            return s;
         }

         int dot = t.lastIndexOf(46);
         if (dot < 0) {
            return null;
         }

         t = t.substring(0, dot);
      }
   }

   private String pick(String topic, Persona p, Dialogue.Mood mood, String relation, Map<String, String> vars, Random rnd, Map<String, List<String>> extra) {
      List<Dialogue.Line> pool = new ArrayList<>();
      List<Dialogue.Line> base = this.topics.get(topic);
      if (base != null) {
         pool.addAll(base);
      }

      if (extra != null) {
         for (Entry<String, List<String>> e : extra.entrySet()) {
            if (e.getKey().equalsIgnoreCase(topic)) {
               Dialogue d = new Dialogue().add(topic, e.getValue(), 4);
               pool.addAll(d.topics.getOrDefault(topic, List.of()));
            }
         }
      }

      if (pool.isEmpty()) {
         return null;
      }

      String arch = p.archetype().id;
      String m = mood.id();
      List<Dialogue.Line> fit = new ArrayList<>();
      List<Integer> w = new ArrayList<>();
      int total = 0;

      for (Dialogue.Line l : pool) {
         if ((l.arch.isEmpty() || l.arch.contains(arch))
            && (l.moods.isEmpty() || l.moods.contains(m))
            && (l.rel.isEmpty() || relation != null && l.rel.contains(relation))
            && fillable(l.text, vars)) {
            int weight = l.weight * (1 + (l.arch.isEmpty() ? 0 : 2) + (l.moods.isEmpty() ? 0 : 2) + (l.rel.isEmpty() ? 0 : 2));
            fit.add(l);
            w.add(weight);
            total += weight;
         }
      }

      if (fit.isEmpty()) {
         return null;
      }

      int roll = rnd.nextInt(total);

      for (int i = 0; i < fit.size(); i++) {
         roll -= w.get(i);
         if (roll < 0) {
            return fill(fit.get(i).text, vars);
         }
      }

      return fill(fit.get(fit.size() - 1).text, vars);
   }

   private static boolean fillable(String text, Map<String, String> vars) {
      Matcher m = VAR.matcher(text);

      while (m.find()) {
         String v = vars.get(m.group(1));
         if (v == null || v.isEmpty()) {
            return false;
         }
      }

      return true;
   }

   public static String fill(String text, Map<String, String> vars) {
      Matcher m = VAR.matcher(text);
      StringBuilder b = new StringBuilder();

      while (m.find()) {
         String v = vars.get(m.group(1));
         m.appendReplacement(b, Matcher.quoteReplacement(v == null ? "" : v));
      }

      m.appendTail(b);
      return b.toString();
   }

   public static String ago(long thenDay, long nowDay) {
      long d = Math.max(0L, nowDay - thenDay);
      if (d == 0L) {
         return "today";
      } else if (d == 1L) {
         return "yesterday";
      } else if (d < 7L) {
         return d + " days ago";
      } else {
         return d < 14L ? "last week" : "a long time ago";
      }
   }

   public static Map<String, String> varsFor(Persona p) {
      Map<String, String> v = new HashMap<>();
      v.put("name", p.name());
      v.put("like", p.favorite());
      v.put("hobby", p.hobby());
      v.put("archetype", p.archetype().id);
      v.put("biomeLike", biomeWord(p.likedBiome()));
      v.put("biomeDislike", biomeWord(p.dislikedBiome()));
      return v;
   }

   public static String biomeWord(String category) {
      if (category == null) {
         return "";
      }

      return switch (category) {
         case "forest" -> "the forest";
         case "plains" -> "the open plains";
         case "desert" -> "the desert";
         case "snowy" -> "the snow";
         case "ocean" -> "the seaside";
         case "jungle" -> "the jungle";
         case "swamp" -> "the swamp";
         case "mountains" -> "the mountains";
         case "savanna" -> "the savanna";
         case "cave" -> "the caves";
         case "mushroom" -> "the mushroom fields";
         case "nether" -> "the Nether";
         case "end" -> "the End";
         default -> category;
      };
   }

   public static String biomeCategory(String biomeId) {
      String b = biomeId == null ? "" : biomeId.toLowerCase(Locale.ROOT);
      if (b.contains(":")) {
         b = b.substring(b.indexOf(58) + 1);
      }

      if (b.contains("nether") || b.contains("crimson") || b.contains("warped") || b.contains("soul") || b.contains("basalt")) {
         return "nether";
      }

      if (b.contains("end")) {
         return "end";
      }

      if (b.contains("deep_dark") || b.contains("dripstone") || b.contains("lush") || b.contains("cave")) {
         return "cave";
      }

      if (b.contains("mushroom")) {
         return "mushroom";
      }

      if (!b.contains("frozen") && !b.contains("snow") && !b.contains("ice") && (!b.contains("grove") || !b.contains("snow"))) {
         if (b.contains("ocean") || b.contains("beach") || b.contains("river") || b.contains("shore")) {
            return "ocean";
         } else if (b.contains("desert") || b.contains("badlands")) {
            return "desert";
         } else if (b.contains("jungle") || b.contains("bamboo")) {
            return "jungle";
         } else if (b.contains("swamp") || b.contains("mangrove")) {
            return "swamp";
         } else if (b.contains("savanna")) {
            return "savanna";
         } else if (b.contains("peak") || b.contains("slope") || b.contains("hill") || b.contains("mountain") || b.contains("windswept") || b.contains("stony")
            )
          {
            return "mountains";
         } else {
            return !b.contains("forest")
                  && !b.contains("taiga")
                  && !b.contains("birch")
                  && !b.contains("grove")
                  && !b.contains("cherry")
                  && !b.contains("wood")
               ? "plains"
               : "forest";
         }
      } else {
         return "snowy";
      }
   }

   record Line(String text, Set<String> arch, Set<String> moods, Set<String> rel, int weight) {
   }

   public enum Mood {
      HAPPY,
      CONTENT,
      SAD,
      SCARED,
      ANGRY,
      TIRED;

      public String id() {
         return this.name().toLowerCase(Locale.ROOT);
      }
   }
}
