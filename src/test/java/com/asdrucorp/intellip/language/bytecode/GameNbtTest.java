package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.nbt.NbtSchemaCodec;
import com.asdrucorp.intellip.language.nbt.NbtSchemas;
import com.asdrucorp.intellip.language.nbt.NbtType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GameNbtTest {

    private final NbtSchemas schemas = GameNbt.read(GameFixtures.classes());

    @Test
    void entitiesAreFoundFromTheirTypeRegistrations() {
        assertThat(schemas.entities()).containsOnlyKeys("minecraft:zombie", "minecraft:weird", "minecraft:player");
        assertThat(schemas.entity("zombie")).isSameAs(schemas.entity("minecraft:zombie"));
    }

    @Test
    void keysAreReadUpTheClassHierarchyWithTheirTypes() {
        NbtType.Compound zombie = schemas.entity("zombie");

        assertThat(zombie.fields()).containsKeys("Fire", "UUID", "CustomName", "Team", "NoAI", "IsBaby");
        assertThat(zombie.field("NoAI")).isEqualTo(new NbtType.Scalar(NbtType.Kind.BOOLEAN, true));
        assertThat(zombie.field("Fire")).isEqualTo(new NbtType.Scalar(NbtType.Kind.INT, true));
        assertThat(zombie.field("Team")).isEqualTo(new NbtType.Scalar(NbtType.Kind.STRING, true));
        assertThat(zombie.field("CustomName")).isEqualTo(NbtType.TEXT);
        assertThat(zombie.complete()).isTrue();
    }

    @Test
    void helpersAreFollowedWithTheirArguments() {
        NbtType.Compound zombie = schemas.entity("zombie");

        // an interface's default method, a static helper handed the key, a key kept in a field by a constructor
        assertThat(zombie.fields()).containsKeys("leash", "last_hurt_by_mob", "InWaterTime");
        assertThat(zombie.field("Brain")).isInstanceOfSatisfying(NbtType.Compound.class,
                brain -> assertThat(brain.fields()).containsOnlyKeys("memories"));
    }

    @Test
    void passengersAreWholeEntitiesKeyedByTheirId() {
        NbtType.Compound zombie = schemas.entity("zombie");

        assertThat(zombie.fields()).containsKeys("id", "Passengers");
        assertThat(zombie.field("Passengers")).isInstanceOfSatisfying(NbtType.ListOf.class, list ->
                assertThat(((NbtType.Compound) list.element()).dispatch()).isEqualTo(NbtType.Dispatch.ENTITY));
    }

    @Test
    void savedKeysThatAreNeverReadAreWriteOnly() {
        NbtType.Compound zombie = schemas.entity("zombie");

        assertThat(zombie.writeOnly()).containsExactlyInAnyOrder("OnGround", "SelectedItem");
        assertThat(zombie.isWriteOnly("NoAI")).isFalse();
        assertThat(zombie.writeComplete()).isTrue();
    }

    @Test
    void aComputedKeyOrAnUnreadableHelperMakesTheCompoundIncomplete() {
        NbtType.Compound weird = schemas.entity("weird");

        assertThat(weird.fields()).containsKey("Known");
        assertThat(weird.complete()).isFalse();
    }

    @Test
    void aTypeWithoutAFactoryUsesItsDeclaredClassOrItsOneConcreteSubclass() {
        assertThat(schemas.entity("player").fields()).containsKeys("XpLevel", "playerGameType", "Fire");
    }

    @Test
    void blockEntitiesKnowTheirKeysAndBlocks() {
        NbtType.Compound chest = schemas.blockEntities().get("minecraft:chest");

        assertThat(chest.fields()).containsKeys("Items", "LootTable", "components");
        assertThat(chest.field("Items")).isInstanceOf(NbtType.ListOf.class);
        assertThat(chest.writeOnly()).containsExactly("id");
        assertThat(schemas.blocks()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "minecraft:chest", "minecraft:chest", "minecraft:trapped_chest", "minecraft:chest"));
        assertThat(schemas.blockEntityOf("trapped_chest")).isSameAs(chest);
    }

    /** A lock's component predicates: keyed by predicate type, each read by the codec that type registers. */
    @Test
    void objectsKeyedByARegistryHoldEachEntryAsItsCodecReadsIt() {
        NbtType lock = schemas.blockEntities().get("minecraft:chest").field("lock");

        assertThat(lock).isInstanceOf(NbtType.Compound.class);
        NbtType.Compound entries = (NbtType.Compound) lock;
        assertThat(entries.fields()).containsOnlyKeys("constant", "add");
        assertThat(((NbtType.Compound) entries.field("constant")).fields()).containsOnlyKeys("value");
    }

    @Test
    void withoutTheGameNothingIsRead() {
        assertThat(GameNbt.read(new ClassIndex(Map.of()))).isSameAs(NbtSchemas.EMPTY);
    }

    @Test
    void theCacheGivesBackTheSameSchemas() throws IOException {
        StringWriter written = new StringWriter();
        NbtSchemaCodec.write(schemas, written);
        NbtSchemas back = NbtSchemaCodec.read(new StringReader(written.toString())).orElseThrow();

        NbtType.Compound zombie = back.entity("zombie");
        assertThat(zombie.fields().keySet()).isEqualTo(schemas.entity("zombie").fields().keySet());
        assertThat(zombie.writeOnly()).isEqualTo(schemas.entity("zombie").writeOnly());
        assertThat(back.entity("weird").complete()).isFalse();
        assertThat(((NbtType.Compound) ((NbtType.ListOf) zombie.field("Passengers")).element()).dispatch())
                .isEqualTo(NbtType.Dispatch.ENTITY);
        assertThat(back.blocks()).isEqualTo(schemas.blocks());
        StringWriter again = new StringWriter();
        NbtSchemaCodec.write(back, again);
        assertThat(again.toString()).isEqualTo(written.toString());
    }

    @Test
    void anotherFormatIsNotRead() {
        assertThat(NbtSchemaCodec.read(new StringReader("{\"format\": 0}"))).isEmpty();
        assertThat(NbtSchemaCodec.read(new StringReader("not json"))).isEmpty();
    }
}
