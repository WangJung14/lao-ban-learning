package com.laoban.content.application.port.out;

import java.util.Set;
import java.util.UUID;

/** Called only during content revision assembly, in the owning transaction. */
public interface RevisionMediaInheritance {
    void copyWord(UUID word, int from, int to);
    void copyWordPreservingAll(UUID word, int from, int to);
    void copyCharacter(UUID character, int from, int to, Set<String> readings, boolean keepStroke);
}
