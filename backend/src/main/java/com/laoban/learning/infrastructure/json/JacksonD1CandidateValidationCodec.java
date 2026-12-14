package com.laoban.learning.infrastructure.json;

import static com.laoban.learning.domain.AuthoringDraft.require;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.learning.application.port.out.D1CandidateValidationCodec;
import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1CandidateValidation.Payload;
import com.laoban.learning.domain.D1CandidateValidation.Report;
import com.laoban.learning.domain.D1Editorial.RightsDecision;
import com.laoban.learning.domain.D1Materialization.Plan;
import com.laoban.learning.domain.D1MediaEvidence;
import com.laoban.learning.domain.LearningValidationException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.UUID;

@Component
@Profile("test")
@ConditionalOnProperty(name = "learning.authoring.d1.enabled", havingValue = "true")
public class JacksonD1CandidateValidationCodec implements D1CandidateValidationCodec {
    // Names the implemented experimental closure, not an approved learner runtime policy.
    private static final String QUIZ_VERSION = "D1_CORE_QUIZ_CANDIDATE_V1";
    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    public Payload report(
            Snapshot draft, Plan plan, D1MediaEvidence.Result media, RightsDecision rights) {
        var pins = plan.pins();
        require(
                pins.fullyReviewed()
                        && rights != null
                        && rights.draftId().equals(draft.id())
                        && rights.version() == draft.version()
                        && rights.learningReleaseId().equals(draft.reservedReleaseId())
                        && rights.pins().equals(pins)
                        && rights.actorCurrent()
                        && "CLEARED".equals(rights.status())
                        && rights.offlineAllowed(),
                "RIGHTS_STALE",
                "Exact current cleared candidate rights required");
        require(
                media.mediaChecksPass()
                        && media.draftId().equals(draft.id())
                        && media.version() == draft.version()
                        && media.snapshot().dependency().equals(draft.dependency())
                        && media.snapshot().catalogRightsDigest() != null
                        && media.snapshot().textDecisionId() != null
                        && media.snapshot().missingWordAudio() == 0
                        && media.snapshot().missingCharacterStroke() == 0
                        && !media.snapshot().assets().isEmpty()
                        && media.checkedAssets() == media.snapshot().assets().size()
                        && media.checkedBytes()
                                == media.snapshot().assets().stream()
                                        .mapToLong(D1MediaEvidence.Asset::sizeBytes)
                                        .sum()
                        && media.snapshot().assets().stream()
                                .allMatch(a -> a.allowed() && a.offlineDecisionId() != null),
                "STALE_EVIDENCE",
                "Verified exact catalog media and rights required");
        JsonNode definitions;
        try {
            definitions = mapper.readTree(plan.definitions());
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new LearningValidationException("INVALID_CONTENT", "Invalid reviewed graph");
        }
        var policies =
                new D1PublicationDigests.Policies(
                        oneVersion(definitions.path("readings"), "normalizationVersion"),
                        QUIZ_VERSION,
                        oneVersion(definitions.path("templates"), "generatorVersion"),
                        oneVersion(definitions.path("policies"), "policyVersion"));
        // The release policy has one concrete scheduler config, not merely a shared label.
        oneVersion(definitions.path("policies"), "configDigest");
        var payload =
                D1PublicationDigests.reportPayload(
                        new D1PublicationDigests.Binding(
                                draft.id(),
                                draft.version(),
                                draft.dependency(),
                                pins.contextDigest()),
                        new D1PublicationDigests.Pins(
                                draft.reservedReleaseId(),
                                pins.contentDigest(),
                                pins.reviewSetDigest(),
                                policies,
                                media.snapshot().catalogRightsDigest(),
                                new D1PublicationDigests.Rights(
                                        rights.learningReleaseId(),
                                        pins.contentDigest(),
                                        rights.id(),
                                        rights.status(),
                                        rights.offlineAllowed())));
        return new Payload(D1CanonicalJson.canonical(payload), D1CanonicalJson.digest(payload));
    }

    private static String oneVersion(JsonNode rows, String field) {
        var versions = new HashSet<String>();
        for (JsonNode row : rows) versions.add(row.path(field).asText());
        require(
                versions.size() == 1 && !versions.contains(""),
                "POLICY_PIN",
                "Candidate release requires one exact version for " + field);
        return versions.iterator().next();
    }

    @Override
    public String approve(Report report, UUID decisionId, UUID reviewer) {
        return D1CanonicalJson.digest(
                D1PublicationDigests.approvalPayload(
                        report.payload().digest(),
                        new D1PublicationDigests.Approval(
                                decisionId, reviewer, "APPROVED", true, report.payload().digest()),
                        report.actorId()));
    }
}
