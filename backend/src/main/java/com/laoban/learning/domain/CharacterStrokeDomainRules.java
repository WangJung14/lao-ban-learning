package com.laoban.learning.domain;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/**
 * 09F.01 domain rules for ordered Han character occurrences (preserving repeated characters and
 * supplementary Unicode codepoints) and stroke data eligibility without inferred strokes.
 */
public final class CharacterStrokeDomainRules {
    public enum StrokeEligibilityStatus {
        ELIGIBLE,
        BLOCKED_MISSING_STROKE,
        BLOCKED_CORRUPT_STROKE,
        BLOCKED_RIGHTS_PENDING,
        BLOCKED_COUNT_MISMATCH
    }

    public record HanPosition(int codepointPosition, String character) {}

    private CharacterStrokeDomainRules() {}

    public static List<HanPosition> extractHanPositions(String wordHanzi) {
        if (wordHanzi == null || wordHanzi.isBlank()) {
            throw new LearningValidationException(
                    "WORD_HANZI_EMPTY", "Word Hanzi must not be blank");
        }
        String nfc = Normalizer.normalize(wordHanzi, Normalizer.Form.NFC);
        int[] codePoints = nfc.codePoints().toArray();
        List<HanPosition> positions = new ArrayList<>();
        for (int index = 0; index < codePoints.length; index++) {
            int cp = codePoints[index];
            if (isHanCodePoint(cp)) {
                positions.add(new HanPosition(index, new String(Character.toChars(cp))));
            }
        }
        return List.copyOf(positions);
    }

    public static boolean isHanCodePoint(int codePoint) {
        return codePoint == '〇'
                || Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN;
    }

    public static StrokeEligibilityStatus evaluateStrokeEligibility(
            boolean strokeAssetLinked,
            boolean strokePayloadValid,
            Integer payloadStrokeCount,
            Integer declaredStrokeCount,
            String assetStatus,
            String assetReviewStatus,
            String assetRightsStatus) {
        if (!strokeAssetLinked) {
            return StrokeEligibilityStatus.BLOCKED_MISSING_STROKE;
        }
        if (!strokePayloadValid || payloadStrokeCount == null || payloadStrokeCount <= 0) {
            return StrokeEligibilityStatus.BLOCKED_CORRUPT_STROKE;
        }
        if (declaredStrokeCount == null || !declaredStrokeCount.equals(payloadStrokeCount)) {
            return StrokeEligibilityStatus.BLOCKED_COUNT_MISMATCH;
        }
        if (!"READY".equals(assetStatus)
                || !"APPROVED".equals(assetReviewStatus)
                || !"CLEARED".equals(assetRightsStatus)) {
            return StrokeEligibilityStatus.BLOCKED_RIGHTS_PENDING;
        }
        return StrokeEligibilityStatus.ELIGIBLE;
    }
}
