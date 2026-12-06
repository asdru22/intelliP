# Welcome to intelliP!
# Highlighting, errors and completions come from the Minecraft command tree.
# Press Ctrl+Space anywhere for completions, or just start typing.

scoreboard objectives add kills playerKillCount
scoreboard players add @a[scores={kills=1..}] kills 1

execute as @a[tag=!spawned] at @s run tp @s ~ ~1 ~
execute if score @s kills matches 10.. run give @s minecraft:diamond_sword 1

effect give @e[type=minecraft:zombie,distance=..16] minecraft:glowing 10 0 true
setblock ~ ~-1 ~ minecraft:oak_stairs[facing=north] replace
summon minecraft:armor_stand ~ ~ ~ {NoGravity:1b,Tags:["marker"]}
tellraw @a {"text":"Round over!","color":"gold","bold":true}

# Macro line (1.20.2+)
$say Hello $(player)!

# Mistakes are underlined:
effect give @s minecraft:speed lots
gibe @s minecraft:stone
