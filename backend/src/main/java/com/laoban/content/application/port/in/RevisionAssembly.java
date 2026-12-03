package com.laoban.content.application.port.in;

import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/** Owns revision creation and draft advancement. A caller may assemble its
 * dependent immutable rows only in the same transaction as the new revision.
 */
public interface RevisionAssembly {
    int wordRevision(UUID draft, UUID word, Integer requested);
    int characterRevision(UUID character, Integer requested);
    record StrokeTarget(String hanzi, Integer strokeCount) {}
    StrokeTarget strokeTarget(UUID character, int revisionNo);
    void requireDraftLevel(UUID draft, UUID level);
    int reviseWord(UUID actor, UUID draft, UUID word, int expected, BiConsumer<Integer, String> assemble);
    int reviseCharacter(UUID actor, UUID character, int expected, BiConsumer<Integer, Set<String>> assemble);
}
