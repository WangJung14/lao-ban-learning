package com.laoban.learning.domain;

/**
 * 09H.01 domain rules for audio asset eligibility and exact reading linkage. Evaluates each
 * media asset ID independently (same-hash distinct assets never share approval/rights) and
 * marks missing/corrupt/revoked/unapproved audio explicitly unavailable with zero TTS fallback.
 */
public final class AudioLinkageDomainRules {
    public enum ReadingRole {
        LEXICAL,
        CONTEXTUAL_SURFACE,
        CHARACTER_REFERENCE
    }

    public enum AudioEligibilityStatus {
        ELIGIBLE,
        UNAVAILABLE_MISSING,
        UNAVAILABLE_CORRUPT,
        UNAVAILABLE_REVOKED,
        UNAVAILABLE_RIGHTS_PENDING,
        UNAVAILABLE_UNAPPROVED
    }

    private AudioLinkageDomainRules() {}

    public static AudioEligibilityStatus evaluateAssetEligibility(
            boolean assetPresent,
            boolean bytesIntegrityVerified,
            String assetStatus,
            String reviewStatus,
            String rightsStatus) {
        if (!assetPresent) {
            return AudioEligibilityStatus.UNAVAILABLE_MISSING;
        }
        if (!bytesIntegrityVerified) {
            return AudioEligibilityStatus.UNAVAILABLE_CORRUPT;
        }
        if (!"READY".equals(assetStatus) || "RESTRICTED".equals(rightsStatus)) {
            return AudioEligibilityStatus.UNAVAILABLE_REVOKED;
        }
        if (!"APPROVED".equals(reviewStatus)) {
            return AudioEligibilityStatus.UNAVAILABLE_UNAPPROVED;
        }
        if (!"CLEARED".equals(rightsStatus)) {
            return AudioEligibilityStatus.UNAVAILABLE_RIGHTS_PENDING;
        }
        return AudioEligibilityStatus.ELIGIBLE;
    }
}
