package com.laoban.learning.domain;

import java.text.Normalizer;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/** 09E.02 domain rules for lexical target identity, primary-sense binding, and provenance. */
public final class TargetDomainRules {
    private static final Pattern TARGET_CODE_PATTERN =
            Pattern.compile("^[a-z0-9][a-z0-9_-]{1,63}$");
    private static final Pattern PROVENANCE_PATTERN =
            Pattern.compile("^[A-Za-z0-9_.:/#-]{3,500}$");

    private TargetDomainRules() {}

    public static String validateTargetCode(String targetCode) {
        if (targetCode == null || !TARGET_CODE_PATTERN.matcher(targetCode.trim()).matches()) {
            throw new LearningValidationException(
                    "TARGET_CODE_INVALID",
                    "targetCode must match ^[a-z0-9][a-z0-9_-]{1,63}$");
        }
        return targetCode.trim();
    }

    public static String validateSenseGlossVi(String gloss) {
        if (gloss == null || gloss.isBlank()) {
            throw new LearningValidationException(
                    "TARGET_GLOSS_EMPTY", "senseGlossVi must not be blank");
        }
        String nfc = Normalizer.normalize(gloss.trim(), Normalizer.Form.NFC);
        if (nfc.length() > 500) {
            throw new LearningValidationException(
                    "TARGET_GLOSS_TOO_LONG", "senseGlossVi exceeds 500 chars");
        }
        return nfc;
    }

    public static String validateProvenanceRef(String provenanceRef) {
        if (provenanceRef == null
                || !PROVENANCE_PATTERN.matcher(provenanceRef.trim()).matches()) {
            throw new LearningValidationException(
                    "TARGET_PROVENANCE_INVALID",
                    "provenanceRef is missing or malformed");
        }
        return provenanceRef.trim();
    }

    public static String computeTargetRevisionDigest(
            UUID targetId,
            UUID wordId,
            int wordRevisionNo,
            String senseGlossVi,
            String canonicalReading,
            String contextNote,
            String provenanceRef) {
        return CanonicalDigest.sha256Hex(
                List.of(
                        "09E.02-target-rev-v1",
                        targetId.toString(),
                        wordId.toString(),
                        Integer.toString(wordRevisionNo),
                        senseGlossVi,
                        canonicalReading,
                        contextNote == null ? "" : contextNote.trim(),
                        provenanceRef));
    }
}
