package com.asdrucorp.intellip.git;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GitStatusTest {

    @Test
    void readsBranchUpstreamAndChanges() {
        String output = String.join("\0",
                "# branch.oid 0123456789abcdef0123456789abcdef01234567",
                "# branch.head main",
                "# branch.upstream origin/main",
                "# branch.ab +2 -1",
                "1 .M N... 100644 100644 100644 aaaa bbbb datapack/data/ns/function/load.mcfunction",
                "1 A. N... 000000 100644 100644 0000 cccc datapack/new file.json",
                "1 .D N... 100644 100644 000000 aaaa aaaa gone.txt",
                "2 R. N... 100644 100644 100644 aaaa aaaa R100 renamed.json",
                "old.json",
                "u UU N... 100644 100644 100644 100644 a b c conflict.mcfunction",
                "? untracked.png",
                "! ignored.zip",
                "");

        GitStatus status = GitStatus.parse(output);

        assertThat(status.branch()).isEqualTo("main");
        assertThat(status.head()).isEqualTo("0123456");
        assertThat(status.upstream()).isEqualTo("origin/main");
        assertThat(status.ahead()).isEqualTo(2);
        assertThat(status.behind()).isEqualTo(1);
        assertThat(status.hasConflicts()).isTrue();
        assertThat(status.changes()).containsExactly(
                new GitChange("conflict.mcfunction", GitChange.Kind.CONFLICTED),
                new GitChange("datapack/data/ns/function/load.mcfunction", GitChange.Kind.MODIFIED),
                new GitChange("datapack/new file.json", GitChange.Kind.ADDED),
                new GitChange("gone.txt", GitChange.Kind.DELETED),
                new GitChange("renamed.json", GitChange.Kind.RENAMED, "old.json"),
                new GitChange("untracked.png", GitChange.Kind.UNTRACKED));
        assertThat(status.changes().get(1).name()).isEqualTo("load.mcfunction");
        assertThat(status.changes().get(1).folder()).isEqualTo("datapack/data/ns/function");
    }

    @Test
    void freshRepositoryHasNoHeadAndDetachedHeadNoBranch() {
        GitStatus fresh = GitStatus.parse("# branch.oid (initial)\0# branch.head master\0");
        assertThat(fresh.head()).isNull();
        assertThat(fresh.branch()).isEqualTo("master");
        assertThat(fresh.upstream()).isNull();
        assertThat(fresh.changes()).isEqualTo(List.of());

        GitStatus detached = GitStatus.parse("# branch.oid abcdef1234567\0# branch.head (detached)\0");
        assertThat(detached.branch()).isNull();
        assertThat(detached.head()).isEqualTo("abcdef1");
    }
}
