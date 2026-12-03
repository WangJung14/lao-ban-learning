package com.laoban.content.application.service;

import com.laoban.audit.application.port.in.AuditService;
import com.laoban.content.application.port.in.RevisionAssembly;
import com.laoban.content.application.port.out.CharacterRepository;
import com.laoban.content.application.port.out.DraftRepository;
import com.laoban.content.application.port.out.WordRepository;
import com.laoban.content.domain.ContentException;
import com.laoban.content.domain.ContentRules;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class RevisionAssemblyImpl implements RevisionAssembly {
    private final WordRepository words;
    private final CharacterRepository characters;
    private final DraftRepository drafts;
    private final AuditService audit;

    public RevisionAssemblyImpl(WordRepository words, CharacterRepository characters,
                                DraftRepository drafts, AuditService audit) {
        this.words = words;
        this.characters = characters;
        this.drafts = drafts;
        this.audit = audit;
    }

    @Override
    public int wordRevision(UUID draft, UUID word, Integer requested) {
        drafts.find(draft, false).orElseThrow(() -> ContentException.missing("Managed draft not found"));
        int current = words.currentRevision(draft, word).orElseThrow(() -> ContentException.missing("Word not in draft"));
        int revision = requested == null ? current : requested;
        if (revision < 1) {
            throw ContentException.invalid("Revision number must be positive");
        }
        words.revision(word, revision).orElseThrow(() -> ContentException.missing("Word revision not found"));
        return revision;
    }

    @Override
    public int characterRevision(UUID character, Integer requested) {
        if (requested != null && requested < 1) {
            throw ContentException.invalid("Revision number must be positive");
        }
        return (requested == null ? characters.latest(character, false) : characters.revision(character, requested))
            .orElseThrow(() -> ContentException.missing("Character revision not found")).revisionNo();
    }

    @Override
    public StrokeTarget strokeTarget(UUID character, int revisionNo) {
        var revision = characters.revision(character, revisionNo)
            .orElseThrow(() -> ContentException.missing("Character revision not found"));
        return new StrokeTarget(revision.hanzi(), revision.strokeCount());
    }

    @Override
    public void requireDraftLevel(UUID draft, UUID level) {
        var target = drafts.find(draft, false).orElseThrow(() -> ContentException.missing("Managed draft not found"));
        if (!target.id().equals(level)) {
            throw ContentException.conflict("Draft does not belong to level");
        }
    }

    @Override
    public int reviseWord(UUID actor, UUID draft, UUID word, int expected, BiConsumer<Integer, String> assemble) {
        audit.requireAdmin(actor);
        drafts.find(draft, true).orElseThrow(() -> ContentException.missing("Managed draft not found"));
        var before = words.find(draft, word).orElseThrow(() -> ContentException.missing("Word not in draft"));
        ContentRules.version(before.revisionNo(), expected);
        int next = words.append(word, before.content(), actor);
        words.insertCharacterLinks(word, next, before.characters());
        assemble.accept(next, before.pinyin());
        words.attach(draft, word, next);
        drafts.bump(draft);
        return next;
    }

    @Override
    public int reviseCharacter(UUID actor, UUID character, int expected, BiConsumer<Integer, Set<String>> assemble) {
        audit.requireAdmin(actor);
        var before = characters.latest(character, true).orElseThrow(() -> ContentException.missing("Character not found"));
        ContentRules.version(before.revisionNo(), expected);
        int next = expected + 1;
        characters.append(character, next, before.content(), actor);
        assemble.accept(next, before.readings().stream().map(r -> r.pinyin()).collect(Collectors.toSet()));
        return next;
    }
}
