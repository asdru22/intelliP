package com.asdrucorp.intellip.git;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The GitHub Actions workflow a project gets for releases ({@code .github/workflows/packs.yml}). On every push it
 * checks the JSON files and zips every pack of the repository (each folder with a {@code pack.mcmeta}, zipped with that
 * file at the root, as Minecraft wants); for a tag starting with {@code v} it publishes a GitHub release with the zips
 * attached and the tag's message as notes. The IDE's New Release pushes such a tag.
 */
public final class ReleaseWorkflow {

    /** Where the workflow lives, relative to the repository root. */
    public static final String PATH = ".github/workflows/packs.yml";

    private static final Pattern VERSION = Pattern.compile("^(.*?)(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?$");

    static final String TEXT = """
            # Written by intelliP. Checks the JSON files and zips every pack of this repository (each folder with a
            # pack.mcmeta) on every push. When a tag starting with "v" is pushed (intelliP: Git > New Release...), it
            # also publishes a GitHub release named after the tag, with the zips attached and the tag's message as notes.
            name: Packs

            on:
              push:
                branches: ['**']
                tags: ['v*']
              pull_request:
              workflow_dispatch:

            permissions:
              contents: write

            jobs:
              packs:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@v5

                  - name: Check JSON files
                    run: |
                      status=0
                      while IFS= read -r -d '' file; do
                        if ! jq empty "$file" >/dev/null 2>&1; then
                          echo "::error file=${file#./}::Invalid JSON"
                          status=1
                        fi
                      done < <(find . -path '*/.*' -prune -o -type f \\( -name '*.json' -o -name '*.mcmeta' \\) -print0)
                      exit $status

                  - name: Zip packs
                    run: |
                      mkdir -p "$RUNNER_TEMP/packs"
                      version="${GITHUB_REF_NAME//\\//-}"
                      repo="${GITHUB_REPOSITORY#*/}"
                      found=0
                      while IFS= read -r -d '' meta; do
                        dir="$(dirname "$meta")"
                        if [ "$dir" = "." ]; then name="$repo"; else name="$repo-$(basename "$dir")"; fi
                        (cd "$dir" && zip -q -r -X "$RUNNER_TEMP/packs/$name-$version.zip" . -x '.*' '*/.*')
                        echo "Zipped ${dir#./} into $name-$version.zip"
                        found=1
                      done < <(find . -path '*/.*' -prune -o -type f -name pack.mcmeta -print0)
                      if [ "$found" = 0 ]; then
                        echo "::error::No pack.mcmeta found"
                        exit 1
                      fi

                  - uses: actions/upload-artifact@v5
                    with:
                      name: packs
                      path: ${{ runner.temp }}/packs/*.zip

                  - name: Publish release
                    if: startsWith(github.ref, 'refs/tags/v')
                    env:
                      GH_TOKEN: ${{ github.token }}
                    run: |
                      # The checkout holds the tag without its message: fetch the annotated tag for the notes.
                      git fetch --force origin "refs/tags/$GITHUB_REF_NAME:refs/tags/$GITHUB_REF_NAME"
                      if gh release view "$GITHUB_REF_NAME" >/dev/null 2>&1; then
                        gh release upload "$GITHUB_REF_NAME" "$RUNNER_TEMP"/packs/*.zip --clobber
                      else
                        gh release create "$GITHUB_REF_NAME" "$RUNNER_TEMP"/packs/*.zip --title "$GITHUB_REF_NAME" --notes-from-tag --verify-tag
                      fi
            """;

    private ReleaseWorkflow() {
    }

    public static String text() {
        return TEXT;
    }

    public static boolean exists(Path root) {
        return Files.isRegularFile(root.resolve(PATH));
    }

    /** Writes the workflow into the project, replacing one that is there. */
    public static Path write(Path root) throws IOException {
        Path file = root.resolve(PATH);
        Files.createDirectories(file.getParent());
        Files.writeString(file, TEXT);
        return file;
    }

    /**
     * The tag a new release suggests: the highest existing one with its last number raised ({@code v1.2.3} →
     * {@code v1.2.4}, {@code 2} → {@code 3}), or {@code v1.0.0} for the first.
     */
    public static String nextTag(List<String> tags) {
        for (String tag : tags) {
            Matcher matcher = VERSION.matcher(tag);
            if (!matcher.matches()) {
                continue;
            }
            int last = matcher.group(4) != null ? 4 : matcher.group(3) != null ? 3 : 2;
            StringBuilder next = new StringBuilder(matcher.group(1));
            for (int group = 2; group <= last; group++) {
                if (group > 2) {
                    next.append('.');
                }
                long number = Long.parseLong(matcher.group(group));
                next.append(group == last ? number + 1 : number);
            }
            return next.toString();
        }
        return "v1.0.0";
    }
}
