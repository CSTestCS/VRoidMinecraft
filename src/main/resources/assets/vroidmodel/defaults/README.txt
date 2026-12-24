VRoid Avatar - quick setup (v2)
===============================

Every avatar lives in its own folder inside  config/vroidmodel/avatars/ :

  avatars/
    Alice/
      avatar.vrm                        the character (VRoid Studio export, VRM 0.x or 1.0)
      armor/
        minecraft__iron_helmet.vrm      shown while an iron helmet is worn  (namespace__item)
        leather_chestplate.vrm          (item name without namespace also works)
        _feet.vrm                       fallback for ANY boots (_head, _chest, _legs, _feet)
      wet/                              optional wet variant of any of the above
        avatar.vrm
        armor/minecraft__iron_helmet.vrm
      avatar.json                       optional settings (see avatars/avatar.json.example)
    Bob/
      avatar.vrm
      ...

Armor models are ADDED to the avatar. Make them in VRoid Studio: dress the same base character
in the outfit/armor and export a .vrm. The mod automatically drops VRoid's base body, face, eyes
and hair from armor files and keeps only the clothing (materials named ..._CLOTH).
Leather armor dye colours tint the model assigned to that leather piece.

Animations: idle/walk/run/strafe/sneak/swim/fly/sit/ride/sword/block motion-capture clips are
built in (plus procedural climb, fall, sleep, punch, eat/drink and aiming).

Per-character animation overrides: drop a Mixamo .fbx into  avatars/<Name>/overrides/  named
after the animation it replaces, then /vroid reload. It is retargeted automatically.
  Names: Idle, Walk, Run, WalkBackwards, WalkLeft, WalkRight, SneakIdle, SneakForward, Swim,
         Flying, Sit, RideMob, SwordAttack, Block   ("GenericWalk.fbx" style names work too)
.fbx files in config/vroidmodel/animations/ replace a clip for every avatar.

Armor extras (see FORMAT.md in the source for details):
  iron_helmet~2.vrm  or  armor/iron_helmet/<any>.vrm     random variations, one per wearer
  iron_helmet@75.vrm  @50  @25                            shown below that % durability
  diamond_chestplate+gems.vrm                             an extra model worn with the piece, with
                                                          its own prefixes/settings (~2+gems, +gems@50)
  empty_head.vrm  empty_chest.vrm  empty_legs.vrm  empty_feet.vrm   only while that slot is bare
  _head.vrm ... _feet.vrm fallbacks get the pixels of the armor they stand for painted on, fitted to
                                                          the model; its own texture stays on as shading
                                                          (resource packs and modded armor work too)
  Armor trims are painted onto every armor model the same way, with their real pattern and colours.
  config.json: "fallbackArmorColorMode": "texture" (default), or "tint" / "recolor" to only take over
  the armor's colours; "fallbackArmorColors": false leaves fallbacks alone; "armorTrims": false hides trims.
  Sheep given an avatar wear one random clothing item (armor/wool*.vrm if present) in their wool colour.

Zombies: 10% of zombies/husks/drowned appear as a random avatar (green tint, drowned teal).
  Zombie-only animation overrides: config/vroidmodel/zombie_overrides/ (or avatars/<Name>/zombie_overrides/).
  /vroid mob <avatar|random|none|clear> [variant]   give the mob you look at (or the nearest) an avatar
                                          (saved per world in config/vroidmodel/worlds/)
  /vroid zombies <percent>                /vroid randomplayers true|false
Wind moves hair and cloth above Y 70 (strong in thunderstorms); submerged hair floats up.
A Jump.fbx override replaces the procedural jump. Wet characters get a wet sheen (no wet files needed).
Diamond and chainmail armor are semi-transparent (config: armorMaterials).
Distant avatars update at half rate (>24 blocks) and skip physics (>48 blocks) (config: performance).
Avatars load on first use in the background and unload after 3 unused minutes, so many avatar
folders cost nothing; textures are loaded on demand and scaled to 1024 px (performance.maxTextureSize).

Iron, gold, copper and diamond armor models mirror their surroundings like polished metal
(config: armorMaterials, metallicArmor).
Models are smooth-shaded on load (config: smoothNormals, smoothingAngle).

config.json:
  "avatars": ["Alice", "Bob"]     folders to load (filled automatically on first start)
  "selfAvatar": "Alice"           your default avatar
  "defaultOtherAvatar": ""        avatar for other players nobody assigned ("" = their own skin)

Commands (everything is client-side: only YOU see the avatars, servers and other players are untouched):
  /vroid list                     loaded avatars and who uses which
  /vroid set <avatar>             choose your avatar
  /vroid set <avatar> <player>    make another player appear as an avatar (for you)
  /vroid set none <player>        show that player's normal skin
  /vroid clear [player]           remove an assignment
  /vroid add <folder>             add an avatar folder to the config and reload
  /vroid reload                   reload everything after changing files
  /vroid status [player]          avatar, wet state, drying time, expression, errors
  /vroid items [player]           which armor model each worn piece uses (troubleshooting)
  /vroid speed [animation|global] [multiplier]   animation playback rates
  /vroid camera <blocks>          third-person camera distance (vanilla 4)
  /vroid firstperson body|hand true|false  first-person body / hide vanilla arm
  /vroid firstperson items true|false      true = the avatar's hands hold your items in first person
  /vroid firstperson raise <degrees>       how far the holding arm is raised in first person
  /vroid firstperson offset <blocks>
  /vroid toggle                   all avatars on/off
  /vroid variant <name|default|random> [player]   base-model variant (avatar~<name>.vrm)
  /vroid mobs [list]                     mob types that get random avatars
  /vroid mobs add <type|this> [percent] [#tint] [zombie] [metal[=#hex]] [glow[=0..1]] [size=x]
                                         e.g. minecraft:skeleton 15, somemod:* 5, minecraft:iron_golem 0 metal glow=0.5
  /vroid mobs matchsize true|false       size mob avatars to their mob (gear included)
  /vroid mobs remove <type>
  /vroid fitarmor true|false             fit armor to each avatar's proportions (default on)
  /vroid talk                            talk to the character you look at (also key G)
  /vroid character                       who that character is: mood, likes, friends, memories
  /vroid rename <name|reset>             rename the character you look at (only for you)
  /vroid chatter [true|false]            characters chatting in speech bubbles
  /vroid chatter frequency <x> | now
  /vroid armor [scan]                    check worn armor: vanilla / defined / UNDEFINED (modded)
  /vroid armor define <slot|item> [<material>|default] [shine=0..5] [color=#hex] [transparency=0..95] [glow=0..1]
  /vroid armor clear <slot|item>
  /vroid armor material <name> [shine=..] [color=..] [transparency=..] [glow=..]   edit a set (iron, diamond ...)
  /vroid armor materials                 list the sets' levels
  /vroid emote [name|stop]        emote menu (also key B), play or stop an emote
  /vroid wetvariant true|false    enable the wet variants
  /vroid setwet true|false [player]

Wet rules: water or rain makes a player wet. They dry after 2 consecutive minutes out of
water/rain (dryingTimeSeconds); nearby light sources or a held torch speed this up; entering
the Nether dries instantly.

Expressions: sad when health or hunger is below half (overrides everything), closed eyes while
sleeping, angry while holding a weapon, smiling with high saturation or a positive potion effect,
otherwise neutral. (Hunger, saturation and potion effects are only known for yourself.)
Smiling uses the model's expression named "Smiling" (or "Smile"), never "happy"/Joy. Pick other
names per rule in config.json -> expressions.names.

Emotes: put Mixamo FBX files in emotes/ (shared) or avatars/<Name>/emotes/ and press B.
Name a file "..._loop.fbx" to repeat it, or use the loop toggle beside it in the menu (also used
when characters play it). Moving or attacking ends the emote. Only you see it. Sitting / lying
emotes rest the body on the ground. Characters use emotes with fitting names on their own: talk,
wave, dance (music discs / note blocks nearby), cry, cheer, nod ... (config social.emoteNames).

Transparency: start any .vrm name with transparent<NN>_ or t<NN>_ (NN = % see-through, max 95),
e.g. transparent50_avatar.vrm, t30_avatar_wet.vrm, t60_diamond_helmet.vrm.

Base-model variants: avatars/<Name>/avatar~<name>.vrm next to avatar.vrm (another outfit/look),
wet/avatar~<name>.vrm for its wet version. /vroid variant <name> picks one; random zombies/mobs
get a random variant (randomVariants in config.json).

Other mobs: /vroid mobs add minecraft:skeleton 15 (or "this" for the mob you look at, or a
pattern like somemod:*) - like zombies, also modded mobs. Per-type animations:
mob_overrides/<namespace>__<mob>/*.fbx (e.g. mob_overrides/minecraft__skeleton/Walk.fbx).

Mob size: avatars on mobs take the mob's height (chicken = tiny, iron golem = tall), armor and
held items included. Turn off with /vroid mobs matchsize false.

File-name prefixes (any order): transparent<NN>_ / t<NN>_ (see-through), glowing_, metallic_,
hidehair_ (helmet hides the avatar's hair), withhair_ (item keeps its own hair; item hair is
otherwise ignored). e.g. hidehair_iron_helmet.vrm, glowing_avatar.vrm, withhair_wig.vrm.
avatar.json: "metallic"/"glow" for the avatar body; armorSettings "hideHair"/"keepHair"/"glow".

Armor materials (config armorMaterials): each vanilla set (leather, chainmail, iron, copper,
gold, diamond, netherite, turtle) has shine 0..5, shineColor, transparency 0..95 (%) and glow
0..1. Modded armor: /vroid armor shows undefined pieces; /vroid armor define chest iron
transparency=40 makes the chestplate use the iron chestplate model and iron's look with 40 %
see-through; "default" uses the _chest.vrm fallback. A model's own settings / prefixes win.

Armor fitting (fitArmorToAvatar, default on): armor made on another body is fitted bone by bone
to the avatar's proportions (bone positions, lengths, girth around the avatar's own clothes, plus
armorFitClearance %). armorSettings "fit": false skips it.
Characters (social in config.json): passive and calm neutral mobs with a character model have a
name, personality, mood, memories (per world: worlds/<world>.social.json) and friendships. Press G
to talk to one. They chat with each other in speech bubbles, react to monsters, deaths, weather and
you. Add your own lines in dialogue/*.json (see dialogue/my_lines.json.example).

Runic Survival: its modular armor (built on leather and other vanilla pieces) is recognised by its
material as runic_survival:<material>_<piece> (e.g. runic_survival:bronze_chestplate): define it
with /vroid armor, or add armor/bronze_chestplate.vrm.
