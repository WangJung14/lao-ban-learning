package com.laoban.content.application.service;

import com.laoban.audit.application.port.in.AuditService;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.application.port.in.LevelService;
import com.laoban.content.application.port.out.*;
import com.laoban.content.domain.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.util.UUID;

@Service
public class LevelServiceImpl implements LevelService {
    private final LevelRepository levels;
    private final CurriculumRepository curriculums;
    private final DraftRepository drafts;
    private final AuditService audit;

    public LevelServiceImpl(
            LevelRepository levels,
            CurriculumRepository curriculums,
            DraftRepository drafts,
            AuditService audit) {
        this.levels = levels;
        this.curriculums = curriculums;
        this.drafts = drafts;
        this.audit = audit;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ContentPage<LevelDraft> list(UUID curriculumId, int page, int size) {
        ContentRules.page(page, size);
        curriculums
                .find(curriculumId, false)
                .orElseThrow(() -> ContentException.missing("Curriculum not found"));
        return levels.list(curriculumId, page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public LevelDraft get(UUID id) {
        return levels.findLevel(id).orElseThrow(() -> ContentException.missing("Level not found"));
    }

    @Override
    @Transactional
    public LevelDraft create(UUID actor, UUID curriculumId, String rawCode, LevelDraft.Details d) {
        audit.requireAdmin(actor);
        var curriculum =
                curriculums
                        .find(curriculumId, true)
                        .orElseThrow(() -> ContentException.missing("Curriculum not found"));
        if (curriculum.archived()) throw ContentException.conflict("Curriculum archived");
        UUID id = UUID.randomUUID(), draft = UUID.randomUUID();
        levels.insert(id, curriculumId, ContentRules.code(rawCode), d);
        levels.createDraft(id, draft, "draft-" + draft, d, false);
        var result = get(id);
        audit.record(actor, "LEVEL_CREATED", "LEVEL", id, null, result, null);
        return result;
    }

    @Override
    @Transactional
    public LevelDraft draft(UUID actor, UUID id, String version) {
        audit.requireAdmin(actor);
        var level =
                levels.lockLevel(id).orElseThrow(() -> ContentException.missing("Level not found"));
        if (level.archived() || level.draftId() != null) {
            throw ContentException.conflict("Level archived or already has managed draft");
        }
        if (levels.hasUnmanagedActiveRelease(id)) {
            throw ContentException.conflict(
                    "Legacy release cannot be adopted into a managed draft");
        }
        levels.createDraft(
                id,
                UUID.randomUUID(),
                ContentRules.required(version, 80, "version"),
                new LevelDraft.Details(
                        level.name(),
                        level.description(),
                        level.sortOrder(),
                        level.targetVocabularyCount()),
                true);
        var result = get(id);
        audit.record(actor, "LEVEL_DRAFT_CREATED", "LEVEL", id, level, result, null);
        return result;
    }

    private LevelDraft lock(UUID id, UUID draft, long expected) {
        var level =
                drafts.find(draft, true)
                        .orElseThrow(() -> ContentException.missing("Managed draft not found"));
        if (!id.equals(level.id()))
            throw ContentException.conflict("Draft belongs to another level");
        ContentRules.version(level.rowVersion(), expected);
        return level;
    }

    @Override
    @Transactional
    public LevelDraft update(
            UUID actor, UUID id, UUID draft, long expected, LevelDraft.Details details) {
        audit.requireAdmin(actor);
        var before = lock(id, draft, expected);
        levels.updateDraft(draft, details);
        var after = get(id);
        audit.record(actor, "LEVEL_UPDATED", "LEVEL", id, before, after, null);
        return after;
    }

    @Override
    @Transactional
    public void archive(UUID actor, UUID id, UUID draft, long expected) {
        audit.requireAdmin(actor);
        levels.lockLevel(id).orElseThrow(() -> ContentException.missing("Level not found"));
        var before = lock(id, draft, expected);
        if (levels.hasReleaseHistory(id) || before.actualVocabularyCount() > 0)
            throw ContentException.conflict("Level has released history or draft words");
        levels.archive(id);
        drafts.bump(draft);
        audit.record(actor, "LEVEL_ARCHIVED", "LEVEL", id, before, get(id), null);
    }
}
