package com.asdrucorp.intellip.gamelog;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LogReferenceTest {

    @Test
    void findsAFunctionAndTheLineItsErrorNames() {
        String text = "Failed to load function poopy:load\n"
                + "java.util.concurrent.CompletionException: java.lang.IllegalArgumentException: Whilst parsing command on line 4: "
                + "Incorrect argument for command at position 17: ...n hi with <--[HERE]";

        List<LogReference.Found> found = LogReference.find(text);

        assertThat(found).hasSize(1);
        assertThat(text.substring(found.getFirst().start(), found.getFirst().end())).isEqualTo("poopy:load");
        assertThat(found.getFirst().reference()).isEqualTo(new LogReference("poopy:load", LogReference.Kind.FUNCTION, 4));
    }

    @Test
    void wordsAroundAnIdHintAtItsKind() {
        String text = "Couldn't load tag minecraft:load as it is missing following references: poopy:load (from file/poopy pack)";

        assertThat(LogReference.find(text)).extracting(LogReference.Found::reference).containsExactly(
                new LogReference("minecraft:load", LogReference.Kind.TAG, 0),
                new LogReference("poopy:load", LogReference.Kind.ANY, 0));
        assertThat(LogReference.find("ran #my_pack:tick.")).singleElement().satisfies(found -> {
            assertThat(found.start()).isEqualTo(4);
            assertThat(found.reference()).isEqualTo(new LogReference("my_pack:tick", LogReference.Kind.TAG, 0));
        });
    }

    @Test
    void ignoresUrlsPathsTimesAndJavaExceptions() {
        assertThat(LogReference.find("Environment: discoveryUrl=https://discovery.minecraftservices.com/x")).isEmpty();
        assertThat(LogReference.find("Failed to validate 'C:\\Users\\Ale\\saves\\creative fun'")).isEmpty();
        assertThat(LogReference.find("java.lang.IllegalArgumentException: Whilst parsing at 12:30")).isEmpty();
        assertThat(LogReference.find("Asdru[local:E:e8d6e635] logged in")).isEmpty();
    }

    @Test
    void bestMatchPrefersTheKindTheMessageNames() {
        List<String> files = List.of(
                "minecraft/tags/function/load.json",
                "poopy/function/load.mcfunction",
                "poopy/function/sub/load.mcfunction",
                "poopy/advancement/load.json",
                "poopy/tags/function/load.json");

        assertThat(new LogReference("poopy:load", LogReference.Kind.FUNCTION, 0).bestMatch(files))
                .contains("poopy/function/load.mcfunction");
        assertThat(new LogReference("poopy:load", LogReference.Kind.ANY, 0).bestMatch(files))
                .contains("poopy/function/load.mcfunction");
        assertThat(new LogReference("poopy:load", LogReference.Kind.TAG, 0).bestMatch(files))
                .contains("poopy/tags/function/load.json");
        assertThat(new LogReference("minecraft:load", LogReference.Kind.TAG, 0).bestMatch(files))
                .contains("minecraft/tags/function/load.json");
        assertThat(new LogReference("poopy:missing", LogReference.Kind.ANY, 0).bestMatch(files)).isEmpty();
        // function/sub/load is the function poopy:sub/load, not poopy:load
        assertThat(new LogReference("poopy:load", LogReference.Kind.FUNCTION, 0)
                .bestMatch(List.of("poopy/function/sub/load.mcfunction"))).isEmpty();
        assertThat(new LogReference("poopy:sub/load", LogReference.Kind.FUNCTION, 0).bestMatch(files))
                .contains("poopy/function/sub/load.mcfunction");
    }

    @Test
    void legacyPluralFoldersMatchToo() {
        assertThat(new LogReference("old:tick", LogReference.Kind.FUNCTION, 0)
                .bestMatch(List.of("old/functions/tick.mcfunction"))).contains("old/functions/tick.mcfunction");
    }
}
