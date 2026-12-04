package com.laoban.release.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

public final class ReleaseValidation {
    private ReleaseValidation() {}

    public record Request(UUID draftId, long expectedDraftVersion, UUID expectedActiveReleaseId) {}

    public record Draft(
            UUID id,
            UUID levelId,
            long version,
            UUID activeReleaseId,
            Integer targetCount,
            boolean archived,
            boolean importActive,
            String releaseVersion) {}

    public record Word(
            UUID id,
            String hanzi,
            boolean defaultAudio,
            boolean examples,
            boolean partOfSpeech,
            boolean image) {}

    public record Link(
            UUID wordId,
            int position,
            UUID characterId,
            int revisionNo,
            String hanzi,
            String reading,
            boolean readingExists) {}

    public record CharacterRevision(UUID id, int revisionNo, boolean stroke, boolean audio) {}

    public record Asset(
            UUID id,
            long rowVersion,
            String format,
            String sha256,
            long sizeBytes,
            String status,
            String reviewStatus,
            String rightsStatus) {
        public boolean eligible() {
            return "READY".equals(status)
                    && "APPROVED".equals(reviewStatus)
                    && "CLEARED".equals(rightsStatus);
        }
    }

    public record Rights(UUID id, String status, boolean offlineAllowed) {
        public Rights(UUID id, String status) {
            this(id, status, false);
        }
    }

    public record Candidate(
            Draft draft,
            String canonicalContent,
            List<Word> words,
            List<Link> links,
            List<CharacterRevision> characters,
            List<Asset> assets,
            List<UUID> invalidTopics) {}

    public enum Severity {
        ERROR,
        WARNING
    }

    public enum Code {
        EMPTY_RELEASE,
        VERSION_LABEL_REQUIRED,
        TARGET_COUNT_MISMATCH,
        IMPORT_ACTIVE,
        LEVEL_ARCHIVED,
        TOPIC_INVALID,
        CHARACTER_LINK_INVALID,
        CHARACTER_REVISION_CONFLICT,
        DEFAULT_AUDIO_MISSING,
        STROKE_MISSING,
        MEDIA_INELIGIBLE,
        MEDIA_INTEGRITY_FAILED,
        TEXT_RIGHTS_REQUIRED,
        OPTIONAL_EXAMPLES_MISSING,
        OPTIONAL_POS_MISSING,
        OPTIONAL_IMAGE_MISSING,
        OPTIONAL_CHARACTER_AUDIO_MISSING,
        TARGET_COUNT_UNSET
    }

    public record Issue(
            Code code, Severity severity, String entityType, UUID entityId, String message) {}

    public record Counts(
            long words,
            long characters,
            long links,
            long wordsWithDefaultAudio,
            long charactersWithStroke) {}

    public record Report(
            UUID draftId,
            long draftVersion,
            UUID expectedActiveReleaseId,
            String contentDigest,
            String validationDigest,
            boolean valid,
            Counts counts,
            long issueCount,
            List<Issue> issues,
            boolean truncated) {}

    public static String digest(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static boolean validVersionLabel(String value) {
        return value != null
                && value.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")
                && !value.startsWith("draft-");
    }

    public static Report evaluate(Candidate candidate, Rights rights, Set<UUID> invalidBytes) {
        var draft = candidate.draft();
        List<Issue> issues = new ArrayList<>();
        if (candidate.words().isEmpty()) error(issues, Code.EMPTY_RELEASE, "RELEASE", draft.id());
        if (!validVersionLabel(draft.releaseVersion()))
            error(issues, Code.VERSION_LABEL_REQUIRED, "RELEASE", draft.id());
        if (draft.archived()) error(issues, Code.LEVEL_ARCHIVED, "LEVEL", draft.levelId());
        if (draft.importActive()) error(issues, Code.IMPORT_ACTIVE, "RELEASE", draft.id());
        if (draft.targetCount() == null)
            warning(issues, Code.TARGET_COUNT_UNSET, "LEVEL", draft.levelId());
        else if (draft.targetCount() != candidate.words().size())
            error(issues, Code.TARGET_COUNT_MISMATCH, "LEVEL", draft.levelId());
        for (UUID topic : candidate.invalidTopics())
            error(issues, Code.TOPIC_INVALID, "TOPIC", topic);
        if (rights == null || !"CLEARED".equals(rights.status()))
            error(issues, Code.TEXT_RIGHTS_REQUIRED, "RELEASE", draft.id());

        Map<UUID, List<Link>> byWord = new HashMap<>();
        Map<UUID, Integer> pinned = new HashMap<>();
        Set<UUID> conflicting = new HashSet<>();
        for (var link : candidate.links()) {
            byWord.computeIfAbsent(link.wordId(), key -> new ArrayList<>()).add(link);
            Integer old = pinned.putIfAbsent(link.characterId(), link.revisionNo());
            if (old != null && old != link.revisionNo()) conflicting.add(link.characterId());
        }
        for (UUID id : conflicting)
            error(issues, Code.CHARACTER_REVISION_CONFLICT, "CHARACTER", id);
        for (var word : candidate.words()) {
            int[] cps = word.hanzi().codePoints().toArray();
            var links = byWord.getOrDefault(word.id(), List.of());
            Set<Integer> seen = new HashSet<>();
            long expected =
                    Arrays.stream(cps)
                            .filter(
                                    cp ->
                                            Character.UnicodeScript.of(cp)
                                                    == Character.UnicodeScript.HAN)
                            .count();
            boolean valid = links.size() == expected && expected > 0;
            for (var link : links) {
                int position = link.position();
                valid &=
                        position >= 0
                                && position < cps.length
                                && seen.add(position)
                                && link.hanzi().codePointCount(0, link.hanzi().length()) == 1
                                && Character.UnicodeScript.of(cps[position])
                                        == Character.UnicodeScript.HAN
                                && cps[position] == link.hanzi().codePointAt(0)
                                && link.readingExists();
            }
            if (!valid) error(issues, Code.CHARACTER_LINK_INVALID, "WORD", word.id());
            if (!word.defaultAudio()) error(issues, Code.DEFAULT_AUDIO_MISSING, "WORD", word.id());
            if (!word.examples())
                warning(issues, Code.OPTIONAL_EXAMPLES_MISSING, "WORD", word.id());
            if (!word.partOfSpeech()) warning(issues, Code.OPTIONAL_POS_MISSING, "WORD", word.id());
            if (!word.image()) warning(issues, Code.OPTIONAL_IMAGE_MISSING, "WORD", word.id());
        }
        for (var character : candidate.characters()) {
            if (!character.stroke())
                error(issues, Code.STROKE_MISSING, "CHARACTER", character.id());
            if (!character.audio())
                warning(issues, Code.OPTIONAL_CHARACTER_AUDIO_MISSING, "CHARACTER", character.id());
        }
        for (var asset : candidate.assets()) {
            if (!asset.eligible()) error(issues, Code.MEDIA_INELIGIBLE, "ASSET", asset.id());
            if (invalidBytes.contains(asset.id()))
                error(issues, Code.MEDIA_INTEGRITY_FAILED, "ASSET", asset.id());
        }
        issues.sort(
                Comparator.comparing(Issue::severity)
                        .thenComparing(i -> i.code().name())
                        .thenComparing(Issue::entityType)
                        .thenComparing(Issue::entityId));
        String contentDigest = digest(candidate.canonicalContent());
        var evidence =
                new StringBuilder("validation-v1\n")
                        .append(contentDigest)
                        .append('\n')
                        .append(draft.id())
                        .append('\n')
                        .append(draft.version())
                        .append('\n')
                        .append(draft.activeReleaseId())
                        .append('\n')
                        .append(rights == null ? "null" : rights.id())
                        .append('\n')
                        .append(rights == null ? "PENDING" : rights.status())
                        .append('\n');
        candidate.assets().stream()
                .sorted(Comparator.comparing(Asset::id))
                .forEach(
                        asset ->
                                evidence.append(asset.id())
                                        .append(':')
                                        .append(asset.rowVersion())
                                        .append(':')
                                        .append(asset.status())
                                        .append(':')
                                        .append(asset.reviewStatus())
                                        .append(':')
                                        .append(asset.rightsStatus())
                                        .append('\n'));
        issues.forEach(
                issue ->
                        evidence.append(issue.severity())
                                .append(':')
                                .append(issue.code())
                                .append(':')
                                .append(issue.entityType())
                                .append(':')
                                .append(issue.entityId())
                                .append('\n'));
        long strokeCount =
                candidate.characters().stream()
                        .filter(CharacterRevision::stroke)
                        .map(CharacterRevision::id)
                        .distinct()
                        .count();
        var counts =
                new Counts(
                        candidate.words().size(),
                        pinned.size(),
                        candidate.links().size(),
                        candidate.words().stream().filter(Word::defaultAudio).count(),
                        strokeCount);
        boolean valid = issues.stream().noneMatch(issue -> issue.severity() == Severity.ERROR);
        return new Report(
                draft.id(),
                draft.version(),
                draft.activeReleaseId(),
                contentDigest,
                digest(evidence.toString()),
                valid,
                counts,
                issues.size(),
                List.copyOf(issues.subList(0, Math.min(100, issues.size()))),
                issues.size() > 100);
    }

    private static void error(List<Issue> issues, Code code, String type, UUID id) {
        issues.add(new Issue(code, Severity.ERROR, type, id, message(code)));
    }

    private static void warning(List<Issue> issues, Code code, String type, UUID id) {
        issues.add(new Issue(code, Severity.WARNING, type, id, message(code)));
    }

    private static String message(Code code) {
        return switch (code) {
            case EMPTY_RELEASE -> "Release must contain vocabulary";
            case VERSION_LABEL_REQUIRED -> "Assign a valid release version before publication";
            case TARGET_COUNT_MISMATCH -> "Vocabulary count differs from configured target";
            case IMPORT_ACTIVE -> "Import is queued or processing";
            case LEVEL_ARCHIVED -> "Level or curriculum archived";
            case TOPIC_INVALID -> "Word references missing or archived draft topic";
            case CHARACTER_LINK_INVALID -> "Character positions or contextual reading invalid";
            case CHARACTER_REVISION_CONFLICT -> "More than one revision of a character in release";
            case DEFAULT_AUDIO_MISSING -> "Eligible default word audio required";
            case STROKE_MISSING -> "Eligible stroke data required";
            case MEDIA_INELIGIBLE -> "Media not ready, approved and cleared";
            case MEDIA_INTEGRITY_FAILED -> "Stored media missing or checksum mismatch";
            case TEXT_RIGHTS_REQUIRED -> "Exact snapshot distribution authorization required";
            case OPTIONAL_EXAMPLES_MISSING -> "No example sentence";
            case OPTIONAL_POS_MISSING -> "No part of speech";
            case OPTIONAL_IMAGE_MISSING -> "No image";
            case OPTIONAL_CHARACTER_AUDIO_MISSING -> "No standalone character audio";
            case TARGET_COUNT_UNSET -> "Vocabulary target not configured";
        };
    }
}
