package com.asdrucorp.intellip.language.sounds;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SoundsDocumentTest {

    private static final String FILE = """
            {
              "entity.demo.roar": {
                "sounds": [
                  "demo:roar1",
                  {"name": "demo:roar2", "volume": 0.5, "pitch": 1.2, "weight": 3, "stream": true}
                ],
                "subtitle": "subtitles.demo.roar"
              },
              "block.demo.hum": {
                "replace": true,
                "sounds": [{"name": "minecraft:block.beacon.ambient", "type": "event"}]
              }
            }
            """;

    @Test
    void parsesEventsInFileOrder() {
        SoundsDocument document = SoundsDocument.parse(FILE);

        assertThat(document.valid()).isTrue();
        assertThat(document.events()).extracting(SoundEvent::name).containsExactly("entity.demo.roar", "block.demo.hum");
        SoundEvent roar = document.events().getFirst();
        assertThat(roar.subtitle()).isEqualTo("subtitles.demo.roar");
        assertThat(roar.replace()).isFalse();
        assertThat(roar.sounds()).containsExactly(SoundEntry.of("demo:roar1", false),
                new SoundEntry("demo:roar2", false, 0.5, 1.2, 3, true, null, null));
        SoundEvent hum = document.events().get(1);
        assertThat(hum.replace()).isTrue();
        assertThat(hum.sounds()).containsExactly(SoundEntry.of("minecraft:block.beacon.ambient", true));
    }

    @Test
    void invalidTextIsShownButNotEdited() {
        SoundsDocument document = SoundsDocument.parse("{\"a\": {\"sounds\": [\"x\"]}");

        assertThat(document.valid()).isFalse();
        assertThat(document.events()).extracting(SoundEvent::name).containsExactly("a");
        assertThatThrownBy(() -> document.without("a")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void newEventGoesAfterTheLastIndentedLikeIt() {
        String text = SoundsDocument.parse(FILE).with(null, new SoundEvent("item.demo.zap", false, "subtitles.demo.zap",
                List.of(SoundEntry.of("demo:zap", false), SoundEntry.of("demo:zap2", false).withVolume(0.8))));

        assertThat(text).isEqualTo("""
                {
                  "entity.demo.roar": {
                    "sounds": [
                      "demo:roar1",
                      {"name": "demo:roar2", "volume": 0.5, "pitch": 1.2, "weight": 3, "stream": true}
                    ],
                    "subtitle": "subtitles.demo.roar"
                  },
                  "block.demo.hum": {
                    "replace": true,
                    "sounds": [{"name": "minecraft:block.beacon.ambient", "type": "event"}]
                  },
                  "item.demo.zap": {
                    "sounds": [
                      "demo:zap",
                      {"name": "demo:zap2", "volume": 0.8}
                    ],
                    "subtitle": "subtitles.demo.zap"
                  }
                }
                """);
        assertThat(SoundsDocument.parse(text).events()).hasSize(3);
    }

    @Test
    void editRewritesOnlyThatEventAndKeepsUnknownKeys() {
        String file = """
                {
                  "a": {"sounds": ["x:a"], "custom": 1},
                  "b": {"sounds": ["x:b"]}
                }
                """;
        SoundsDocument document = SoundsDocument.parse(file);
        String text = document.with("a", document.event("a").orElseThrow().withName("c").withReplace(true));

        assertThat(text).isEqualTo("""
                {
                  "c": {
                    "replace": true,
                    "sounds": [
                      "x:a"
                    ],
                    "custom": 1
                  },
                  "b": {"sounds": ["x:b"]}
                }
                """);
    }

    @Test
    void emptyOrBlankFileGetsItsFirstEvent() {
        SoundEvent event = new SoundEvent("a", false, null, List.of());

        assertThat(SoundsDocument.parse("").with(null, event)).isEqualTo("""
                {
                  "a": {
                    "sounds": []
                  }
                }
                """);
        assertThat(SoundsDocument.parse("{}").with(null, event)).isEqualTo("""
                {
                  "a": {
                    "sounds": []
                  }
                }""");
    }

    @Test
    void withoutRemovesTheMemberAndItsComma() {
        SoundsDocument document = SoundsDocument.parse("""
                {
                  "a": {},
                  "b": {},
                  "c": {}
                }""");

        assertThat(document.without("a")).isEqualTo("""
                {
                  "b": {},
                  "c": {}
                }""");
        assertThat(document.without("b")).isEqualTo("""
                {
                  "a": {},
                  "c": {}
                }""");
        assertThat(document.without("c")).isEqualTo("""
                {
                  "a": {},
                  "b": {}
                }""");
        assertThat(SoundsDocument.parse("{\"a\": {}}").without("a")).isEqualTo("{}");
        assertThat(document.without("missing")).isEqualTo(document.text());
    }

    @Test
    void lineOfFindsTheEvent() {
        assertThat(SoundsDocument.parse(FILE).lineOf("block.demo.hum")).isEqualTo(9);
        assertThat(SoundsDocument.parse(FILE).lineOf("nope")).isZero();
    }

    @Test
    void decimalsAreWrittenShort() {
        assertThat(SoundsDocument.decimal(1.0)).isEqualTo("1");
        assertThat(SoundsDocument.decimal(0.80)).isEqualTo("0.8");
        assertThat(SoundsDocument.entry(SoundEntry.of("a", true).withPitch(2.0))).isEqualTo(
                "{\"name\": \"a\", \"type\": \"event\", \"pitch\": 2}");
    }

    @Test
    void soundsFileIsTheNamespacesSoundsJson() {
        Path sounds = Path.of("pack", "assets", "demo", "sounds.json");
        assertThat(SoundsFile.of(sounds)).contains(new SoundsFile(sounds, "demo"));
        assertThat(SoundsFile.of(Path.of("pack", "assets", "demo", "sounds", "sounds.json"))).isEmpty();
        assertThat(SoundsFile.of(Path.of("pack", "data", "demo", "sounds.json"))).isEmpty();
    }
}
