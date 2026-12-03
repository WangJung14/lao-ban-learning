package com.laoban.content.application.port.in;
import com.laoban.content.domain.LevelDraft;
import java.util.UUID;
/** Internal cross-module use case. Call only in a transaction. */
public interface DraftAccessService { LevelDraft lockManagedDraft(UUID id); }
