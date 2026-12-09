package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.language.GameKnowledge;

import com.asdrucorp.intellip.language.BlockStates;
import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.bytecode.ClassIndex;
import com.asdrucorp.intellip.language.bytecode.GameComponents;
import com.asdrucorp.intellip.language.bytecode.GameNbt;
import com.asdrucorp.intellip.language.component.ComponentInfo;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.nbt.NbtSchemaCodec;
import com.asdrucorp.intellip.language.nbt.NbtSchemas;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Reads entity and block entity NBT from the real game ({@code ~/.intellip/minecraft/<version>/server.jar}) and checks
 * vanilla-style commands against it: they must give no warning, and a misspelled key must. Skipped where no version with
 * its server jar and reports is cached (CI, a fresh checkout); tests stay offline.
 */
class EntityNbtAuditTest {

    /** Commands written the way the game expects them: none may warn. */
    private static final List<String> VALID = List.of(
            "summon zombie ~ ~ ~ {NoAI:1b,PersistenceRequired:1b,IsBaby:1b,CustomName:\"Bob\",Tags:[\"a\"],Health:10f}",
            "summon minecraft:zombie ~ ~ ~ {CanPickUpLoot:true,Silent:1b,Glowing:1b,Invulnerable:1b,Fire:20s,Air:300s}",
            "summon armor_stand ~ ~ ~ {Invisible:1b,Marker:1b,NoGravity:1b,Small:1b,ShowArms:1b,NoBasePlate:1b,"
                    + "Pose:{Head:[0f,10f,0f]}}",
            "summon villager ~ ~ ~ {VillagerData:{profession:\"minecraft:farmer\",level:2,type:\"minecraft:plains\"},"
                    + "Offers:{Recipes:[]}}",
            "summon item ~ ~ ~ {Item:{id:\"minecraft:diamond\",count:1},PickupDelay:10s,Age:-32768s}",
            "summon zombie ~ ~ ~ {equipment:{mainhand:{id:\"minecraft:diamond_sword\",count:1}},"
                    + "drop_chances:{mainhand:0f},DeathLootTable:\"minecraft:entities/zombie\"}",
            "summon creeper ~ ~ ~ {powered:1b,Fuse:30s,ExplosionRadius:3b,ignited:1b}",
            "summon pig ~ ~ ~ {Passengers:[{id:\"minecraft:zombie\",NoAI:1b,IsBaby:1b}]}",
            "summon falling_block ~ ~ ~ {BlockState:{Name:\"minecraft:sand\"},Time:1}",
            "summon tnt ~ ~ ~ {fuse:80s}",
            "summon text_display ~ ~ ~ {text:{text:\"hi\",color:\"red\"},background:0,billboard:\"center\"}",
            "summon block_display ~ ~ ~ {block_state:{Name:\"minecraft:stone\"},Tags:[\"x\"]}",
            "summon area_effect_cloud ~ ~ ~ {Radius:3f,Duration:200,potion_contents:{potion:\"minecraft:healing\"}}",
            "summon arrow ~ ~ ~ {pickup:1b,damage:4d,Motion:[0d,1d,0d]}",
            "summon minecraft:marker ~ ~ ~ {data:{a:1}}",
            "setblock ~ ~ ~ chest{Items:[{Slot:0b,id:\"minecraft:stone\",count:1}],"
                    + "LootTable:\"minecraft:chests/simple_dungeon\"}",
            "setblock ~ ~ ~ minecraft:command_block{Command:\"say hi\",auto:1b,TrackOutput:0b}",
            "setblock ~ ~ ~ spawner{SpawnData:{entity:{id:\"minecraft:zombie\"}},Delay:20s}",
            "setblock ~ ~ ~ furnace[facing=north]{CustomName:\"Oven\"}",
            "data merge entity @e[type=zombie,limit=1] {NoAI:1b}",
            "data merge entity @s {Tags:[\"x\"]}",
            "data modify entity @e[type=zombie,limit=1] Health set value 5f",
            "data get entity @e[type=item,limit=1] Item.id",
            "data get entity @e[type=zombie,limit=1] Brain.memories",
            "data get entity @s Inventory[0].components");

    @Test
    void vanillaStyleCommandsGiveNoWarnings() throws IOException {
        for (Path version : cachedVersions()) {
            LanguageSupport support = support(version, read(version));
            for (String command : VALID) {
                assertThat(support.diagnose(command)).as(version.getFileName() + ": " + command).isEmpty();
            }
        }
    }

    @Test
    void aMisspelledKeyWarnsWithTheRightOne() throws IOException {
        for (Path version : cachedVersions()) {
            LanguageSupport support = support(version, read(version));
            List<Diagnostic> problems = support.diagnose("summon zombie ~ ~ ~ {NoAi:1b}");
            assertThat(problems).hasSize(1);
            assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);
            assertThat(problems.getFirst().message()).contains("did you mean 'NoAI'");
            assertThat(support.diagnose("data get entity @e[type=zombie,limit=1] Helth").getFirst().message())
                    .contains("did you mean 'Health'");
        }
    }

    /** Item components: numbers and names their codecs accept, read from the game's code. */
    @Test
    void itemComponentRangesAndNamesComeFromTheGame() throws IOException {
        for (Path version : cachedVersions()) {
            LanguageSupport support = support(version, read(version));
            assertThat(support.diagnose("give @s diamond_sword[max_stack_size=1,rarity=epic,max_damage=100,damage=5]"))
                    .isEmpty();
            assertThat(support.diagnose("give @s diamond[max_stack_size=100]")).extracting(Diagnostic::message)
                    .containsExactly("Value 100 is out of range: expected int 1..99");
            assertThat(support.diagnose("give @s diamond[rarity=epik]").getFirst().message())
                    .contains("did you mean 'epic'");
        }
    }

    @Test
    void keysAreCompleted() throws IOException {
        for (Path version : cachedVersions()) {
            LanguageSupport support = support(version, read(version));
            String line = "summon zombie ~ ~ ~ {NoA";
            List<String> labels = support.complete(line, line.length()).items().stream()
                    .map(CompletionItem::label).toList();
            assertThat(labels).contains("NoAI");
        }
    }

    /** Where the game reads an id or a map keyed by an enum's names, those are completed. */
    @Test
    void idsAndEquipmentSlotsAreCompleted() throws IOException {
        for (Path version : cachedVersions()) {
            LanguageSupport support = support(version, read(version));
            assertThat(labels(support, "summon zombie ~ ~ ~ {equipment:{")).contains("mainhand", "head");
            assertThat(labels(support, "summon zombie ~ ~ ~ {equipment:{mainhand:{")).contains("id", "count");
            assertThat(labels(support, "summon zombie ~ ~ ~ {equipment:{mainhand:{id:\"diamond_s"))
                    .contains("\"minecraft:diamond_sword");
            assertThat(labels(support, "summon item ~ ~ ~ {Item:{id:")).contains("\"minecraft:diamond\"");
            assertThat(labels(support, "summon zombie ~ ~ ~ {Passengers:[{id:")).contains("\"minecraft:zombie\"");
        }
    }

    private static List<String> labels(LanguageSupport support, String line) {
        return support.complete(line, line.length()).items().stream().map(CompletionItem::label).toList();
    }

    @Test
    void theCacheGivesTheSameSchemas() throws IOException {
        for (Path version : cachedVersions()) {
            NbtSchemas read = read(version);
            StringWriter written = new StringWriter();
            NbtSchemaCodec.write(read, written);
            NbtSchemas back = NbtSchemaCodec.read(new StringReader(written.toString())).orElseThrow();
            assertThat(back.entities().keySet()).isEqualTo(read.entities().keySet());
            assertThat(back.entity("zombie").fields().keySet()).isEqualTo(read.entity("zombie").fields().keySet());
            StringWriter again = new StringWriter();
            NbtSchemaCodec.write(back, again);
            assertThat(again.toString()).isEqualTo(written.toString());
        }
    }

    private static NbtSchemas read(Path version) throws IOException {
        NbtSchemas schemas = GameNbt.read(new ClassIndex(VanillaDataPack.gameClasses(version)));
        assertThat(schemas.entities()).as("entities of " + version.getFileName()).isNotEmpty();
        return schemas;
    }

    private static LanguageSupport support(Path version, NbtSchemas nbt) throws IOException {
        Path reports = version.resolve("generated/reports");
        RegistryData registries = RegistryData.fromReport(json(reports.resolve("registries.json")));
        BlockStates blocks = BlockStates.fromReport(json(reports.resolve("blocks.json")));
        DataResources resources = new DataResources(DataPackLayout.fromReport(json(reports.resolve("datapack.json"))),
                DataPackContents.EMPTY);
        ComponentInfo components = GameComponents.read(new ClassIndex(VanillaDataPack.gameClasses(version)));
        GameKnowledge game = GameKnowledge.EMPTY.withRegistries(registries).withResources(resources).withBlocks(blocks)
                .withComponents(components).withNbt(nbt);
        return VersionLoader.languages(json(reports.resolve("commands.json")), game, "test").functions();
    }

    private static JsonObject json(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    /** Cached versions with a server jar and the reports this needs. */
    private static List<Path> cachedVersions() throws IOException {
        Path cache = Path.of(System.getProperty("user.home"), ".intellip", "minecraft");
        assumeTrue(Files.isDirectory(cache), "no cached versions");
        List<Path> found = new ArrayList<>();
        try (Stream<Path> versions = Files.list(cache)) {
            for (Path version : versions.toList()) {
                Path reports = version.resolve("generated/reports");
                if (Files.isRegularFile(version.resolve("server.jar"))
                        && Files.isRegularFile(reports.resolve("commands.json"))
                        && Files.isRegularFile(reports.resolve("blocks.json"))
                        && Files.isRegularFile(reports.resolve("datapack.json"))) {
                    found.add(version);
                }
            }
        }
        assumeTrue(!found.isEmpty(), "no cached version with its server jar and reports");
        return found;
    }
}
