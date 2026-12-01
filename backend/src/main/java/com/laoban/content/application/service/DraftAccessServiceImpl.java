package com.laoban.content.application.service;
import com.laoban.content.application.port.in.DraftAccessService;
import com.laoban.content.application.port.out.DraftRepository;
import com.laoban.content.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.UUID;
@Service
public class DraftAccessServiceImpl implements DraftAccessService {
    private final DraftRepository drafts;
    public DraftAccessServiceImpl(DraftRepository drafts){this.drafts=drafts;}
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public LevelDraft lockManagedDraft(UUID id){return drafts.find(id,true).orElseThrow(()->ContentException.missing("Managed draft not found"));}
}
