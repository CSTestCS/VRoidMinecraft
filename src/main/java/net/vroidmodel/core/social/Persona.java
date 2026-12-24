package net.vroidmodel.core.social;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public record Persona(
   String name,
   Persona.Archetype archetype,
   float chattiness,
   float bravery,
   float kindness,
   float curiosity,
   String likedBiome,
   String dislikedBiome,
   boolean likesRain,
   String favorite,
   String hobby
) {
   public static final String[] BIOMES = new String[]{
      "forest", "plains", "desert", "snowy", "ocean", "jungle", "swamp", "mountains", "savanna", "cave", "mushroom", "nether"
   };
   static final String[] NAMES = new String[]{
      "Ada",
      "Alba",
      "Alder",
      "Amber",
      "Anise",
      "Arlo",
      "Aster",
      "Basil",
      "Bea",
      "Birch",
      "Bramble",
      "Briar",
      "Brook",
      "Buttons",
      "Cassia",
      "Cedar",
      "Clover",
      "Cobble",
      "Coral",
      "Cricket",
      "Daisy",
      "Dash",
      "Dewey",
      "Dot",
      "Echo",
      "Elm",
      "Ember",
      "Fable",
      "Fennel",
      "Fern",
      "Fig",
      "Finch",
      "Flint",
      "Fudge",
      "Gale",
      "Ginger",
      "Goldie",
      "Hazel",
      "Heath",
      "Holly",
      "Honey",
      "Iris",
      "Ivy",
      "Jasper",
      "Juniper",
      "Kale",
      "Kestrel",
      "Kit",
      "Lark",
      "Laurel",
      "Lumen",
      "Mabel",
      "Maple",
      "Marigold",
      "Marlo",
      "Meadow",
      "Mica",
      "Milo",
      "Minnow",
      "Mira",
      "Moss",
      "Nettle",
      "Nim",
      "Nova",
      "Nutmeg",
      "Oak",
      "Olive",
      "Onyx",
      "Opal",
      "Otto",
      "Pebble",
      "Penny",
      "Pepper",
      "Pip",
      "Plum",
      "Poppy",
      "Quill",
      "Rain",
      "Reed",
      "Remy",
      "Robin",
      "Rosie",
      "Rowan",
      "Rue",
      "Rusty",
      "Saffron",
      "Sage",
      "Sorrel",
      "Sparrow",
      "Sprout",
      "Sunny",
      "Tansy",
      "Teasel",
      "Thistle",
      "Tilly",
      "Toffee",
      "Tumble",
      "Umber",
      "Vale",
      "Violet",
      "Wren",
      "Willow",
      "Winnie",
      "Yarrow",
      "Zinnia",
      "Biscuit",
      "Clementine",
      "Doodle",
      "Hopper",
      "Juno",
      "Lupin",
      "Merry",
      "Noodle",
      "Orla",
      "Pumpkin",
      "Quince",
      "Rumble",
      "Scout",
      "Tuppence",
      "Waffles"
   };
   static final String[] FAVORITES = new String[]{
      "shiny things",
      "quiet mornings",
      "the smell of rain",
      "flowers",
      "the stars",
      "apples",
      "warm bread",
      "naps in the sun",
      "a good story",
      "the sound of the sea",
      "thunderstorms",
      "fresh snow",
      "berries",
      "sunsets",
      "the moon",
      "pretty stones",
      "mushrooms",
      "carrots",
      "music",
      "the wind in the leaves",
      "campfires",
      "honey",
      "maps",
      "clouds",
      "puddles"
   };
   static final String[] HOBBIES = new String[]{
      "counting clouds",
      "collecting pebbles",
      "humming songs",
      "watching birds",
      "napping",
      "telling stories",
      "exploring",
      "guarding the area",
      "sniffing flowers",
      "practising my dance",
      "thinking about the meaning of things",
      "keeping watch at night",
      "listening to the rain",
      "rearranging rocks",
      "gossiping"
   };

   public static Persona of(UUID id, Persona.Spec spec) {
      Random r = new Random(id.getMostSignificantBits() * 31L + id.getLeastSignificantBits());
      String name = NAMES[r.nextInt(NAMES.length)];
      Persona.Archetype a = Persona.Archetype.values()[r.nextInt(Persona.Archetype.values().length)];
      float chat = 0.35F + r.nextFloat() * 0.65F;
      float brave = r.nextFloat();
      float kind = r.nextFloat();
      float curious = r.nextFloat();
      String liked = BIOMES[r.nextInt(BIOMES.length)];
      String disliked = BIOMES[r.nextInt(BIOMES.length)];
      if (disliked.equals(liked)) {
         disliked = BIOMES[(Arrays.asList(BIOMES).indexOf(liked) + 3) % BIOMES.length];
      }

      boolean rain = r.nextBoolean();
      String fav = FAVORITES[r.nextInt(FAVORITES.length)];
      String hobby = HOBBIES[r.nextInt(HOBBIES.length)];
      switch (a) {
         case CHEERFUL:
            kind = 0.5F + kind * 0.5F;
            chat = Math.max(chat, 0.6F);
            break;
         case GRUMPY:
            kind *= 0.6F;
            break;
         case SHY:
            brave *= 0.5F;
            chat = Math.max(0.3F, chat * 0.6F);
            break;
         case BRAVE:
            brave = 0.7F + brave * 0.3F;
            break;
         case CURIOUS:
            curious = 0.7F + curious * 0.3F;
            break;
         case DRAMATIC:
            chat = Math.max(chat, 0.75F);
            break;
         case SLEEPY:
            chat *= 0.75F;
            break;
         case WISE:
            kind = 0.5F + kind * 0.5F;
      }

      if (spec != null) {
         Persona.Archetype sa = Persona.Archetype.parse(spec.archetype);
         if (sa != null) {
            a = sa;
         }

         if (spec.names != null && !spec.names.isEmpty()) {
            name = spec.names.get(r.nextInt(spec.names.size()));
         }

         if (spec.likes != null && !spec.likes.isEmpty()) {
            fav = spec.likes.get(r.nextInt(spec.likes.size()));
         }

         if (spec.hobby != null && !spec.hobby.isBlank()) {
            hobby = spec.hobby;
         }

         if (spec.biome != null && !spec.biome.isBlank()) {
            liked = spec.biome.toLowerCase(Locale.ROOT);
         }

         if (spec.dislikedBiome != null && !spec.dislikedBiome.isBlank()) {
            disliked = spec.dislikedBiome.toLowerCase(Locale.ROOT);
         }

         if (spec.likesRain != null) {
            rain = spec.likesRain;
         }

         if (spec.chattiness != null) {
            chat = Math.max(0.05F, Math.min(1.0F, spec.chattiness));
         }
      }

      return new Persona(name, a, chat, brave, kind, curious, liked, disliked, rain, fav, hobby);
   }

   public Persona withName(String n) {
      return new Persona(
         n,
         this.archetype,
         this.chattiness,
         this.bravery,
         this.kindness,
         this.curiosity,
         this.likedBiome,
         this.dislikedBiome,
         this.likesRain,
         this.favorite,
         this.hobby
      );
   }

   public enum Archetype {
      CHEERFUL("cheerful"),
      GRUMPY("grumpy"),
      SHY("shy"),
      BRAVE("brave"),
      CURIOUS("curious"),
      DRAMATIC("dramatic"),
      SLEEPY("sleepy"),
      WISE("wise");

      public final String id;

      Archetype(String id) {
         this.id = id;
      }

      public static Persona.Archetype parse(String s) {
         if (s == null) {
            return null;
         }

         for (Persona.Archetype a : values()) {
            if (a.id.equalsIgnoreCase(s.trim())) {
               return a;
            }
         }

         return null;
      }
   }

   public static final class Spec {
      public String archetype;
      public List<String> names = new ArrayList<>();
      public List<String> likes = new ArrayList<>();
      public String hobby;
      public String biome;
      public String dislikedBiome;
      public Boolean likesRain;
      public Float chattiness;
      public Map<String, List<String>> lines = new LinkedHashMap<>();
   }
}
