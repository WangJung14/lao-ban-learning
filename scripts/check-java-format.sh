#!/usr/bin/env bash
set -euo pipefail
# Four-space AOSP Java style; do not mutate the working tree.
# Check Task 08's normalized files and additional Java changes in any future PR.
declare -a files=()
while IFS= read -r -d '' file; do
    if [[ -f "$file" ]]; then
        files+=("$file")
    fi
done < <(
    {
        while IFS= read -r path; do
            printf '%s\0' "$path"
        done < scripts/task08-java-format-files.txt
        if [[ -n "${FORMAT_BASE:-}" ]]; then
            git diff --name-only -z --diff-filter=ACMR "$FORMAT_BASE"...HEAD -- 'backend/src/**/*.java'
        fi
    } | sort -zu
)
if [[ ${#files[@]} -eq 0 ]]; then
    exit 0
fi
jar="${RUNNER_TEMP:-/tmp}/google-java-format-1.25.2.jar"
# Both URLs point to the same pinned upstream release. Fail closed if neither works.
if ! curl --fail --silent --show-error --location --retry 3 --retry-delay 5 \
    https://repo.maven.apache.org/maven2/com/google/googlejavaformat/google-java-format/1.25.2/google-java-format-1.25.2-all-deps.jar -o "$jar"; then
    curl --fail --silent --show-error --location --retry 3 --retry-delay 5 \
        https://github.com/google/google-java-format/releases/download/v1.25.2/google-java-format-1.25.2-all-deps.jar -o "$jar"
fi
printf 'Checking %s Java files\n' "${#files[@]}"
if ! changed=$(java -jar "$jar" --aosp --dry-run --set-exit-if-changed "${files[@]}"); then
    # Diagnostics only: render proposed changes to a temporary file, never rewrite source.
    printf '%s\n' "$changed"
    formatted=$(mktemp)
    trap 'rm -f "$formatted"' EXIT
    while IFS= read -r file; do
        if [[ -n "$file" && -f "$file" ]]; then
            java -jar "$jar" --aosp "$file" > "$formatted"
            diff -u "$file" "$formatted" || true
        fi
    done <<< "$changed"
    exit 1
fi
