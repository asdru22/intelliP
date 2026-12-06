package com.asdrucorp.intellip.git;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.asdrucorp.intellip.git.LineChange.Kind.ADDED;
import static com.asdrucorp.intellip.git.LineChange.Kind.DELETED;
import static com.asdrucorp.intellip.git.LineChange.Kind.MODIFIED;
import static org.assertj.core.api.Assertions.assertThat;

class LineDiffTest {

    @Test
    void sameTextHasNoChanges() {
        assertThat(LineDiff.diff("a\nb\n", "a\nb\n")).isEmpty();
    }

    @Test
    void marksAddedModifiedAndDeletedLines() {
        String base = "a\nb\nc\nd\ne\n";
        assertThat(LineDiff.diff(base, "a\nb\nx\ny\nc\nd\ne\n")).containsExactly(new LineChange(2, 2, ADDED));
        assertThat(LineDiff.diff(base, "a\nB\nc\nd\ne\n")).containsExactly(new LineChange(1, 1, MODIFIED));
        assertThat(LineDiff.diff(base, "a\nd\ne\n")).containsExactly(new LineChange(1, 0, DELETED));
        assertThat(LineDiff.diff(base, "a\nb\nc\nd\n")).containsExactly(new LineChange(4, 0, DELETED));
    }

    @Test
    void findsSeveralBlocks() {
        assertThat(LineDiff.diff("a\nb\nc\nd\ne\nf", "new\na\nB\nC\nc\nd\nf"))
                .containsExactly(new LineChange(0, 1, ADDED), new LineChange(2, 2, MODIFIED),
                        new LineChange(6, 0, DELETED));
    }

    @Test
    void newFileIsAllAdded() {
        assertThat(LineDiff.diff("", "a\nb")).containsExactly(new LineChange(0, 2, ADDED));
        assertThat(LineDiff.diff("a", "")).containsExactly(new LineChange(0, 0, DELETED));
    }

    @Test
    void hugeDifferenceIsOneModifiedBlock() {
        StringBuilder base = new StringBuilder();
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < LineDiff.MAX_EDITS; i++) {
            base.append("old").append(i).append('\n');
            text.append("new").append(i).append('\n');
        }
        List<LineChange> changes = LineDiff.diff("same\n" + base, "same\n" + text);
        assertThat(changes).containsExactly(new LineChange(1, LineDiff.MAX_EDITS, MODIFIED));
    }
}
