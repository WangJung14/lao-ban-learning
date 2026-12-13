package com.laoban.learning.application.service;

import static com.laoban.learning.domain.AuthoringDraft.require;

import com.laoban.learning.application.port.in.D1AuthoringService;
import com.laoban.learning.application.port.out.D1AuthoringCodec;
import com.laoban.learning.application.port.out.D1AuthoringRepository;
import com.laoban.learning.application.port.out.LearningAuthoringDraftRepository;
import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.AuthoringDraft.Receipt;
import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1Authoring;
import com.laoban.learning.domain.D1Authoring.Collection;
import com.laoban.learning.domain.D1Authoring.Operation;
import com.laoban.learning.domain.D1Authoring.Summary;
import com.laoban.learning.domain.LearningValidationException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.UUID;

@Service
@Profile("test")
@ConditionalOnProperty(name="learning.authoring.d1.enabled",havingValue="true")
@Transactional(isolation=Isolation.READ_COMMITTED,timeout=30)
public class D1AuthoringServiceImpl implements D1AuthoringService {
    private final LearningAuthoringDraftRepository drafts;
    private final D1AuthoringRepository items;
    private final D1AuthoringCodec codec;

    public D1AuthoringServiceImpl(LearningAuthoringDraftRepository drafts,D1AuthoringRepository items,
                                 D1AuthoringCodec codec){
        this.drafts=drafts;this.items=items;this.codec=codec;
    }

    @Override
    public Summary create(Actor actor,UUID levelId,byte[] raw){
        authorize(actor);
        var request=codec.create(raw);
        var command=request.root();
        require(levelId.equals(command.dependency().levelId()),"INVALID_CONTENT","Level differs from dependency");
        require(request.expectedActive()==null&&request.baseRelease()==null,"INCOMPATIBLE_CLIENT",
                "Base release editing requires approved learning publication");
        require(drafts.lockCatalog(command.dependency()),"CATALOG_PIN_STALE","Catalog dependency stale");
        String pin=D1AuthoringPin.create(request.payloadDigest());
        var prior=drafts.receipt(actor.userId(),"CREATE",levelId,command.requestId());
        if(prior.isPresent())return replay(prior.get(),pin);
        require(!drafts.openDraftExists(levelId),"OPEN_DRAFT_EXISTS","Only one open draft per level");
        UUID id=UUID.randomUUID();
        drafts.insertDraft(id,UUID.randomUUID(),actor.userId(),command);
        items.register(id);
        drafts.record(actor.userId(),"CREATE",levelId,command.requestId(),new Receipt(id,1,pin));
        drafts.audit(actor.userId(),id,"LEARNING_D1_CREATE",null,1,command.reason());
        return Summary.from(find(id,false),1);
    }

    @Override
    public Summary get(Actor actor,UUID draftId){
        var draft=lock(actor,draftId);
        return Summary.from(draft,draft.version());
    }

    @Override
    public Summary apply(Actor actor,UUID draftId,byte[] raw){
        var draft=lock(actor,draftId);
        var request=codec.apply(raw);
        String pin=D1AuthoringPin.apply(request.payloadDigest());
        var prior=drafts.receipt(actor.userId(),"APPLY",draftId,request.requestId());
        if(prior.isPresent())return replay(prior.get(),pin);
        require(!draft.closed()&&draft.version()==request.version()&&draft.version()<D1Authoring.MAX_REVISION,
                "STALE_DRAFT_VERSION","Draft is stale or closed");
        var changed=new HashSet<String>();
        for(var command:request.commands()){
            require(changed.add(command.collection().name()+":"+command.itemId()),
                    "INVALID_CONTENT","Only one command per item in an atomic batch");
            var current=items.current(draftId,command.collection(),command.itemId());
            if(command.operation()==Operation.APPEND){
                require(current.isEmpty(),"STALE_ITEM","Item already exists");
            }else{
                require(current.filter(command.expected()::equals).isPresent(),"STALE_ITEM","Expected revision differs");
                require(items.deactivate(draftId,command.collection(),command.expected()),"STALE_ITEM","Item changed");
            }
            if(command.operation()!=Operation.REMOVE){
                var value=command.value();
                require(value.ref().id().equals(command.itemId()),"INVALID_CONTENT","Update cannot change identity");
                require(value.ref().revision()>items.highestRevision(draftId,command.collection(),command.itemId()),
                        "STALE_ITEM","Revision must advance past all historical revisions");
                items.insert(draftId,actor.userId(),value);
            }
        }
        require(drafts.advance(draftId,draft.version()),"STALE_DRAFT_VERSION","Draft CAS failed");
        long version=draft.version()+1;
        drafts.record(actor.userId(),"APPLY",draftId,request.requestId(),new Receipt(draftId,version,pin));
        drafts.audit(actor.userId(),draftId,"LEARNING_D1_APPLY",draft.version(),version,"Atomic D1 author commands");
        return Summary.from(draft,version);
    }

    @Override
    public String list(Actor actor,UUID draftId,String collection,long version,int limit,String cursor){
        var draft=lock(actor,draftId);
        require(draft.version()==version,"STALE_DRAFT_VERSION","Draft changed");
        require(limit>=1&&limit<=100,"INVALID_REQUEST","Invalid page limit");
        Collection kind;
        UUID after=null;
        try{
            kind=Collection.valueOf(collection);
            if(cursor!=null){
                String[] parts=cursor.split(":",-1);
                require(parts.length==4&&parts[0].equals(draftId.toString())&&parts[1].equals(collection)
                        &&parts[2].equals(Long.toString(version)),"STALE_DRAFT_VERSION","Cursor is not bound to this draft version");
                after=UUID.fromString(parts[3]);
                require(after.toString().equals(parts[3]),"INVALID_REQUEST","Invalid cursor");
            }
        }catch(IllegalArgumentException e){throw new LearningValidationException("INVALID_REQUEST","Invalid collection or cursor");}
        var rows=items.list(draftId,kind,after,limit+1);
        boolean more=rows.size()>limit;
        var page=java.util.List.copyOf(rows.subList(0,Math.min(limit,rows.size())));
        String next=more?draftId+":"+kind.name()+":"+version+":"+page.getLast().ref().id():null;
        return codec.page(new D1Authoring.Page(version,page,next));
    }

    private void authorize(Actor actor){
        require(actor!=null&&drafts.lockActiveAdmin(actor),"ADMIN_REQUIRED","Current active admin session required");
    }

    private Snapshot find(UUID id,boolean lock){
        return drafts.find(id,lock).orElseThrow(()->new LearningValidationException("DRAFT_NOT_FOUND","Draft not found"));
    }

    private Snapshot lock(Actor actor,UUID id){
        authorize(actor);
        var initial=find(id,false);
        require(drafts.lockCatalog(initial.dependency()),"CATALOG_PIN_STALE","Catalog dependency stale");
        var draft=find(id,true);
        require(items.isD1(id),"DRAFT_NOT_FOUND","D1 draft not found");
        return draft;
    }

    private Summary replay(Receipt prior,String pin){
        require(prior.payloadDigest().equals(pin),"IDEMPOTENCY_CONFLICT","Changed request payload");
        require(items.isD1(prior.draftId()),"IDEMPOTENCY_CONFLICT","Request belongs to another authoring mode");
        return Summary.from(find(prior.draftId(),false),prior.version());
    }

    private static final class D1AuthoringPin{
        static String create(String digest){return com.laoban.learning.domain.CanonicalDigest.sha256Hex(java.util.List.of("d1-create-v1",digest));}
        static String apply(String digest){return com.laoban.learning.domain.CanonicalDigest.sha256Hex(java.util.List.of("d1-apply-v1",digest));}
    }
}
