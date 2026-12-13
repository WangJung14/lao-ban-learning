package com.laoban.learning.infrastructure.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.learning.domain.AuthoringDraft.CatalogPin;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.infrastructure.json.D1PublicationDigests.Approval;
import com.laoban.learning.infrastructure.json.D1PublicationDigests.Binding;
import com.laoban.learning.infrastructure.json.D1PublicationDigests.Pins;
import com.laoban.learning.infrastructure.json.D1PublicationDigests.Policies;
import com.laoban.learning.infrastructure.json.D1PublicationDigests.Rights;

import org.junit.jupiter.api.Test;

import java.util.UUID;

/**
 * Inputs from docs/spikes/09S.02/r1/verify.mjs; expected ASCII canonical SHA-256 vectors
 * independently recomputed.
 */
class D1PublicationDigestsTest {
    private static UUID id(int n) {
        return UUID.fromString("10000000-0000-4000-8000-%012d".formatted(n));
    }

    private static String h(String c) {
        return c.repeat(64);
    }

    @Test
    void r1ReportApprovalAndRightsVectors() {
        var binding = new Binding(id(3), 7, new CatalogPin(id(4), id(5), h("c")), h("d"));
        var policies =
                new Policies("PINYIN_CONTEXT_V2_CANDIDATE", "test-quiz", "test-generator", "5.4.2");
        var rights = new Rights(id(6), h("e"), id(7), "CLEARED", true);
        var pins = new Pins(id(6), h("e"), h("f"), policies, h("a"), rights);
        String expectedReport = "22b8e44c0bdf268a18b5f97d70296268076f1523358162ba5cbc22bbab7d91fa";
        var approval = new Approval(id(8), id(9), "APPROVED", true, expectedReport);
        var actual = D1PublicationDigests.publication(binding, pins, approval, id(10));
        assertThat(actual.reportDigest()).isEqualTo(expectedReport);
        assertThat(actual.validationDigest())
                .isEqualTo("507fb6608a7d47fe15ce0bfd62cc057dac410e9894a2bd5fbd43f8b351f9a785");
        assertThat(actual.rightsDigest())
                .isEqualTo("a1d8d01c3f32ddb3d31e9810cdbf7fb17a972d475161feb5e5942b97bff058cc");
        assertThat(actual.learningRightsDigest())
                .isEqualTo("903306d0d2a6ceed186e8b0765b2363ef6985c413dd1baf45f3804585b518e72");
        assertThat(actual.policyDigest())
                .isEqualTo("15fc06276d598cee119feb33a9ae0c70f3a202f346480b28f76171d942b66e9f");

        var renewed =
                new Pins(
                        id(6),
                        h("e"),
                        h("f"),
                        policies,
                        h("a"),
                        new Rights(id(6), h("e"), id(11), "CLEARED", true));
        assertThatThrownBy(
                        () -> D1PublicationDigests.publication(binding, renewed, approval, id(10)))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(() -> D1PublicationDigests.publication(binding, pins, approval, id(9)))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(
                        () ->
                                D1PublicationDigests.publication(
                                        new Binding(id(3), 8, binding.dependency(), h("d")),
                                        pins,
                                        approval,
                                        id(10)))
                .isInstanceOf(LearningValidationException.class);
        var denied =
                new Pins(
                        id(6),
                        h("e"),
                        h("f"),
                        policies,
                        h("a"),
                        new Rights(id(6), h("e"), id(7), "RESTRICTED", false));
        assertThatThrownBy(
                        () -> D1PublicationDigests.publication(binding, denied, approval, id(10)))
                .isInstanceOf(LearningValidationException.class);
    }
}
