package com.laoban.learning.domain;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/**
 * Internal candidate commands for selecting existing immutable definitions. Not a replacement for
 * D1 AuthorCommand or the canonical V2 wire digest.
 */
public final class AuthoringDraft {
    public static final long MAX_VERSION = 9_007_199_254_740_991L;
    public static final int MAX_CHANGES = 100;

    private AuthoringDraft() {}

    public record Actor(UUID userId, UUID sessionId, UUID accessTokenId) {
        public Actor {
            require(
                    userId != null && sessionId != null && accessTokenId != null,
                    "ACTOR_REQUIRED",
                    "Authenticated actor, session and access token are required");
        }
    }

    public record CatalogPin(UUID levelId, UUID releaseId, String contentDigest) {
        public CatalogPin {
            require(
                    levelId != null
                            && releaseId != null
                            && contentDigest != null
                            && contentDigest.matches("[0-9a-f]{64}"),
                    "INVALID_CATALOG_PIN",
                    "Exact catalog seal is required");
        }
    }

    public record Create(UUID requestId, CatalogPin dependency, String versionCode, String reason) {
        public Create {
            require(
                    requestId != null
                            && dependency != null
                            && versionCode != null
                            && versionCode.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}"),
                    "INVALID_CREATE",
                    "Request, catalog pin and bounded version code are required");
            require(
                    reason != null
                            && !reason.isBlank()
                            && reason.length() <= 500
                            && Normalizer.isNormalized(reason, Normalizer.Form.NFC)
                            && reason.codePoints().noneMatch(Character::isISOControl),
                    "INVALID_REASON",
                    "A nonblank NFC audit reason of at most 500 characters is required");
        }

        public String requestDigest() {
            return CanonicalDigest.sha256Hex(
                    List.of(
                            "authoring-internal-create-v1",
                            dependency.levelId().toString(),
                            dependency.releaseId().toString(),
                            dependency.contentDigest(),
                            versionCode,
                            reason));
        }
    }

    public record Ref(UUID id, int revision) {
        public Ref {
            require(id != null && revision > 0, "INVALID_REF", "Exact positive revision required");
        }
    }

    public enum Operation {
        ADD,
        REPLACE,
        REMOVE
    }

    public enum QuizKind {
        HANZI_TO_MEANING,
        MEANING_TO_HANZI,
        HANZI_TO_PINYIN,
        AUDIO_TO_HANZI
    }

    public record QuizPin(QuizKind kind, Ref template) {
        public QuizPin {
            require(
                    kind != null && template != null,
                    "INVALID_QUIZ_PIN",
                    "Kind and template required");
        }
    }

    public record Selection(Ref card, List<QuizPin> quizzes) {
        public Selection {
            require(
                    card != null && quizzes != null && quizzes.size() <= 4,
                    "INVALID_SELECTION",
                    "Card and at most four quiz pins required");
            var kinds = new HashSet<QuizKind>();
            for (QuizPin quiz : quizzes) {
                require(
                        quiz != null && kinds.add(quiz.kind()),
                        "DUPLICATE_QUIZ",
                        "At most one template per quiz kind");
            }
            quizzes = List.copyOf(quizzes);
        }
    }

    public record Change(UUID wordId, Operation operation, Ref expectedCard, Selection selection) {
        public Change {
            require(
                    wordId != null && operation != null,
                    "INVALID_CHANGE",
                    "Word and operation required");
            require(
                    switch (operation) {
                        case ADD -> expectedCard == null && selection != null;
                        case REPLACE -> expectedCard != null && selection != null;
                        case REMOVE -> expectedCard != null && selection == null;
                    },
                    "INVALID_CHANGE_SHAPE",
                    "Add, replace and remove require exact respective pins");
        }
    }

    public record Apply(UUID draftId, UUID requestId, long expectedVersion, List<Change> changes) {
        public Apply {
            require(
                    draftId != null
                            && requestId != null
                            && expectedVersion > 0
                            && expectedVersion < MAX_VERSION
                            && changes != null
                            && !changes.isEmpty()
                            && changes.size() <= MAX_CHANGES,
                    "INVALID_APPLY",
                    "A bounded nonempty batch and exact version are required");
            var words = new HashSet<UUID>();
            for (Change change : changes) {
                require(
                        change != null && words.add(change.wordId()),
                        "DUPLICATE_WORD",
                        "A batch may modify each word at most once");
            }
            changes = List.copyOf(changes);
        }

        public String requestDigest() {
            var parts = new ArrayList<String>();
            parts.add("authoring-internal-apply-v1");
            parts.add(draftId.toString());
            parts.add(Long.toString(expectedVersion));
            parts.add(Integer.toString(changes.size()));
            for (Change change : changes) {
                parts.add(change.wordId().toString());
                parts.add(change.operation().name());
                appendRef(parts, change.expectedCard());
                if (change.selection() == null) {
                    parts.add("NO_SELECTION");
                } else {
                    parts.add("SELECTION");
                    appendRef(parts, change.selection().card());
                    parts.add(Integer.toString(change.selection().quizzes().size()));
                    for (QuizPin quiz : change.selection().quizzes()) {
                        parts.add(quiz.kind().name());
                        appendRef(parts, quiz.template());
                    }
                }
            }
            return CanonicalDigest.sha256Hex(parts);
        }
    }

    private static void appendRef(List<String> parts, Ref ref) {
        if (ref == null) {
            parts.add("ABSENT");
        } else {
            parts.add("REF");
            parts.add(ref.id().toString());
            parts.add(Integer.toString(ref.revision()));
        }
    }

    public record Snapshot(
            UUID id,
            UUID reservedReleaseId,
            CatalogPin dependency,
            String versionCode,
            long version,
            boolean closed) {}

    public record Receipt(UUID draftId, long version, String payloadDigest) {}

    public record Mutation(UUID draftId, long version, boolean replayed) {}

    public record WordBinding(UUID wordId, int wordRevision, Ref target, Ref card) {}

    /** Structural coverage only: never a valid publication receipt. */
    public record Coverage(long catalogWords, long boundWords, long wordsWithFourQuizzes) {
        public boolean structurallyComplete() {
            return catalogWords > 0
                    && catalogWords == boundWords
                    && boundWords == wordsWithFourQuizzes;
        }
    }

    public record Diagnostic(UUID draftId, long version, Coverage coverage) {
        public boolean publicationEligible() {
            return false;
        }
    }

    public static void require(boolean condition, String code, String message) {
        if (!condition) {
            throw new LearningValidationException(code, message);
        }
    }
}
