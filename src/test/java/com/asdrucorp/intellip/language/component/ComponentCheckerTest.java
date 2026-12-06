package com.asdrucorp.intellip.language.component;

import com.asdrucorp.intellip.language.snbt.SnbtDocument;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ComponentCheckerTest {

    private final ComponentChecker checker = new ComponentChecker(ComponentFixtures.info());

    private List<ComponentChecker.Problem> component(String text) {
        SnbtDocument document = SnbtDocument.parse(text);
        assertThat(document.problems()).as("syntax of " + text).isEmpty();
        return checker.component(document.root());
    }

    private String covered(String text, ComponentChecker.Problem problem) {
        return text.substring(problem.start(), problem.end());
    }

    @Test
    void everyKindOfContentIsAComponent() {
        for (String text : List.of("\"hi\"", "hi", "{\"text\":\"hi\"}", "{text:hi,color:red,bold:true}",
                "{\"translate\":\"a.b\",\"with\":[\"x\",{\"text\":\"y\"},1]}", "{\"translate\":\"a\",\"fallback\":\"b\"}",
                "{\"score\":{\"name\":\"@s\",\"objective\":\"o\"}}", "{\"nbt\":\"a\",\"entity\":\"@s\",\"interpret\":true}",
                "{\"nbt\":\"a\",\"storage\":\"ns:s\"}", "{\"atlas\":\"blocks\",\"sprite\":\"block/stone\"}",
                "{\"text\":\"a\",\"extra\":[{\"text\":\"b\"},\"c\",[\"d\"]]}", "[\"a\",{\"text\":\"b\"}]",
                "{\"text\":\"a\",\"bold\":1b}")) {
            assertThat(component(text)).as(text).isEmpty();
        }
    }

    @Test
    void anObjectWithNoContentIsRejectedAndNamesWhatItNeeds() {
        String text = "{\"tesdaxt\": adsa}";
        List<ComponentChecker.Problem> problems = component(text);

        // the key nobody reads is the likely cause: it carries the error and says what the component needs
        assertThat(problems).hasSize(1);
        ComponentChecker.Problem rejected = problems.getFirst();
        assertThat(rejected.error()).isTrue();
        assertThat(rejected.message()).contains("Unknown key 'tesdaxt'").contains("needs one of").contains("text")
                .contains("translate").contains("score").contains("nbt");
        assertThat(covered(text, rejected)).isEqualTo("\"tesdaxt\"");
        // with no key at all, the whole object is what lacks content
        List<ComponentChecker.Problem> empty = component("{}");
        assertThat(empty).hasSize(1);
        assertThat(empty.getFirst().error()).isTrue();
        assertThat(empty.getFirst().message()).contains("Not a text component");
    }

    @Test
    void anUnknownKeyIsOnlyAWarningBecauseTheGameIgnoresIt() {
        String text = "{\"text\":\"a\",\"colr\":\"red\"}";
        List<ComponentChecker.Problem> problems = component(text);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().error()).isFalse();
        assertThat(covered(text, problems.getFirst())).isEqualTo("\"colr\"");
        assertThat(problems.getFirst().message()).contains("did you mean 'color'");
    }

    @Test
    void anExplicitTypeMustBeKnownAndItsFieldsPresent() {
        String text = "{\"type\":\"txt\",\"text\":\"a\"}";
        ComponentChecker.Problem unknown = component(text).getFirst();
        assertThat(unknown.error()).isTrue();
        assertThat(unknown.message()).contains("did you mean 'text'");
        assertThat(covered(text, unknown)).isEqualTo("\"txt\"");

        assertThat(component("{\"type\":\"minecraft:text\",\"text\":\"a\"}")).isEmpty();
        assertThat(component("{\"type\":\"translatable\",\"text\":\"a\"}")).anyMatch(
                p -> p.error() && p.message().contains("needs 'translate'"));
    }

    @Test
    void booleanStyleFieldsRejectOtherValues() {
        String text = "{\"text\":\"a\",\"bold\":\"yes\"}";
        List<ComponentChecker.Problem> problems = component(text);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().error()).isTrue();
        assertThat(covered(text, problems.getFirst())).isEqualTo("\"yes\"");
    }

    @Test
    void componentsInsideComponentsAreChecked() {
        String text = "{\"text\":\"a\",\"extra\":[{\"tx\":\"b\"}]}";
        List<ComponentChecker.Problem> problems = component(text);

        assertThat(problems).anyMatch(p -> p.error() && covered(text, p).equals("\"tx\""));
        assertThat(component("{\"translate\":\"a\",\"with\":[{\"oops\":1}]}")).anyMatch(ComponentChecker.Problem::error);
    }

    @Test
    void eventsNeedAKnownActionAndItsFields() {
        String unknown = "{\"text\":\"a\",\"click_event\":{\"action\":\"open_urll\",\"url\":\"x\"}}";
        ComponentChecker.Problem problem = component(unknown).getFirst();
        assertThat(problem.error()).isTrue();
        assertThat(problem.message()).contains("did you mean 'open_url'");
        assertThat(covered(unknown, problem)).isEqualTo("\"open_urll\"");

        assertThat(component("{\"text\":\"a\",\"click_event\":{\"action\":\"open_url\"}}"))
                .anyMatch(p -> p.error() && p.message().contains("'open_url' needs 'url'"));
        assertThat(component("{\"text\":\"a\",\"click_event\":{\"url\":\"x\"}}"))
                .anyMatch(p -> p.error() && p.message().contains("needs an 'action'"));
        assertThat(component("{\"text\":\"a\",\"click_event\":{\"action\":\"open_url\",\"url\":\"x\"}}")).isEmpty();
        // an action whose fields could not be read is accepted as long as the game knows its name
        assertThat(component("{\"text\":\"a\",\"click_event\":{\"action\":\"custom\",\"id\":\"a:b\"}}")).isEmpty();
    }

    @Test
    void hoverTextIsAComponentToo() {
        assertThat(component("{\"text\":\"a\",\"hover_event\":{\"action\":\"show_text\",\"value\":{\"text\":\"t\"}}}"))
                .isEmpty();
        assertThat(component("{\"text\":\"a\",\"hover_event\":{\"action\":\"show_text\",\"value\":{\"x\":1}}}"))
                .anyMatch(ComponentChecker.Problem::error);
    }

    @Test
    void styleArgumentsCheckTheirKeys() {
        SnbtDocument good = SnbtDocument.parse("{color:\"red\",bold:true}");
        assertThat(checker.style(good.root())).isEmpty();
        SnbtDocument typo = SnbtDocument.parse("{colr:\"red\"}");
        assertThat(checker.style(typo.root())).hasSize(1).allMatch(p -> !p.error());
    }

    @Test
    void anEmptyInfoChecksNothing() {
        ComponentChecker none = new ComponentChecker(ComponentInfo.EMPTY);

        assertThat(none.isEmpty()).isTrue();
        assertThat(none.component(SnbtDocument.parse("{\"tesdaxt\": adsa}").root())).isEmpty();
    }
}
