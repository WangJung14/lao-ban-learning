package com.laoban.release;

import static org.assertj.core.api.Assertions.assertThat;

import com.laoban.release.domain.ReleaseValidation;
import com.laoban.release.domain.ReleaseValidation.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class ReleaseValidationTest {
    private static final UUID DRAFT = UUID.randomUUID(),
            LEVEL = UUID.randomUUID(),
            WORD = UUID.randomUUID(),
            CHAR = UUID.randomUUID(),
            ASSET = UUID.randomUUID(),
            RIGHTS = UUID.randomUUID();

    private static Candidate candidate(List<Link> links, List<Asset> assets) {
        return new Candidate(
                new Draft(DRAFT, LEVEL, 3, null, 1, false, false, "release-1"),
                "{\"test\":1}",
                List.of(new Word(WORD, "妈妈", true, false, false, false)),
                links,
                List.of(new CharacterRevision(CHAR, 2, true, false)),
                assets,
                List.of());
    }

    private static Link link(int position, int revision) {
        return new Link(WORD, position, CHAR, revision, "妈", "mā", true);
    }

    private static Asset asset(long version, String rights) {
        return new Asset(ASSET, version, "MP3", "a".repeat(64), 100, "READY", "APPROVED", rights);
    }

    @Test
    void warningsDoNotBlockAndRepeatedHanPositionsArePreserved() {
        var report =
                ReleaseValidation.evaluate(
                        candidate(List.of(link(0, 2), link(1, 2)), List.of(asset(2, "CLEARED"))),
                        new Rights(RIGHTS, "CLEARED"),
                        Set.of());
        assertThat(report.valid()).isTrue();
        assertThat(report.counts().links()).isEqualTo(2);
        assertThat(report.counts().characters()).isEqualTo(1);
        assertThat(report.issues()).allMatch(i -> i.severity() == Severity.WARNING);
    }

    @Test
    void rejectsPendingRightsMissingPositionAndChecksumMismatch() {
        var report =
                ReleaseValidation.evaluate(
                        candidate(List.of(link(0, 2)), List.of(asset(1, "PENDING"))),
                        null,
                        Set.of(ASSET));
        assertThat(report.valid()).isFalse();
        assertThat(report.issues())
                .extracting(Issue::code)
                .contains(
                        Code.CHARACTER_LINK_INVALID,
                        Code.TEXT_RIGHTS_REQUIRED,
                        Code.MEDIA_INELIGIBLE,
                        Code.MEDIA_INTEGRITY_FAILED);
    }

    @Test
    void conflictingRevisionsAndOutOfBoundsPositionBlock() {
        var report =
                ReleaseValidation.evaluate(
                        candidate(List.of(link(-1, 1), link(1, 2)), List.of(asset(1, "CLEARED"))),
                        new Rights(RIGHTS, "CLEARED"),
                        Set.of());
        assertThat(report.issues())
                .extracting(Issue::code)
                .contains(Code.CHARACTER_REVISION_CONFLICT, Code.CHARACTER_LINK_INVALID);
    }

    @Test
    void invalidVersionLabelBlocksValidation() {
        var base = candidate(List.of(link(0, 2), link(1, 2)), List.of(asset(2, "CLEARED")));
        var draft = new Draft(DRAFT, LEVEL, 3, null, 1, false, false, "draft-pending");
        var invalid =
                new Candidate(
                        draft,
                        base.canonicalContent(),
                        base.words(),
                        base.links(),
                        base.characters(),
                        base.assets(),
                        base.invalidTopics());
        var report = ReleaseValidation.evaluate(invalid, new Rights(RIGHTS, "CLEARED"), Set.of());
        assertThat(report.valid()).isFalse();
        assertThat(report.issues()).extracting(Issue::code).contains(Code.VERSION_LABEL_REQUIRED);
        assertThat(ReleaseValidation.validVersionLabel("bad version")).isFalse();
    }

    @Test
    void digestBindsMutableReviewStateSeparatelyFromImmutableContent() {
        var a =
                ReleaseValidation.evaluate(
                        candidate(List.of(link(0, 2), link(1, 2)), List.of(asset(2, "CLEARED"))),
                        new Rights(RIGHTS, "CLEARED"),
                        Set.of());
        var b =
                ReleaseValidation.evaluate(
                        candidate(List.of(link(0, 2), link(1, 2)), List.of(asset(3, "CLEARED"))),
                        new Rights(RIGHTS, "CLEARED"),
                        Set.of());
        assertThat(a.contentDigest()).isEqualTo(b.contentDigest());
        assertThat(a.validationDigest()).isNotEqualTo(b.validationDigest());
        assertThat(a.validationDigest()).hasSize(64);
    }
}
