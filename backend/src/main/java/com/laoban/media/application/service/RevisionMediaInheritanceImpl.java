package com.laoban.media.application.service;

import com.laoban.media.application.model.MediaRecords.*;
import com.laoban.content.application.port.out.RevisionMediaInheritance;
import com.laoban.media.application.port.out.MediaRepository;
import com.laoban.media.domain.MediaType;
import com.laoban.media.domain.MediaException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class RevisionMediaInheritanceImpl implements RevisionMediaInheritance {
    private final MediaRepository repository;
    public RevisionMediaInheritanceImpl(MediaRepository repository){this.repository=repository;}

    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void copyWord(UUID word,int from,int to){
        var links=repository.wordLinks(word,from);
        var eligible=eligible(links.stream().map(WordLink::assetId).toList());
        for(var link:links)if(eligible.contains(link.assetId()))
            repository.insertWordLink(new WordLink(UUID.randomUUID(),word,to,link.assetId(),link.mediaType(),
                link.reading(),link.locale(),link.isDefault(),link.position(),link.altText()));
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void copyWordPreservingAll(UUID word, int from, int to) {
        var links = repository.wordLinks(word, from);
        var eligible = eligible(links.stream().map(WordLink::assetId).toList());
        if (links.stream().anyMatch(link -> !eligible.contains(link.assetId()))) {
            throw new MediaException(MediaException.Kind.CONFLICT,
                "Existing word media is no longer eligible; resolve explicitly before linking characters");
        }
        for (var link : links) {
            repository.insertWordLink(new WordLink(UUID.randomUUID(), word, to, link.assetId(),
                link.mediaType(), link.reading(), link.locale(), link.isDefault(),
                link.position(), link.altText()));
        }
    }

    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void copyCharacter(UUID id,int from,int to,Set<String> readings,boolean keepStroke){
        var links=repository.characterLinks(id,from).stream().filter(l->l.mediaType()==MediaType.AUDIO
            ?readings.contains(l.reading()):keepStroke).toList();
        var eligible=eligible(links.stream().map(CharacterLink::assetId).toList());
        for(var link:links)if(eligible.contains(link.assetId()))
            repository.insertCharacterLink(new CharacterLink(UUID.randomUUID(),id,to,link.assetId(),link.mediaType(),
                link.reading(),link.locale(),link.isDefault(),link.strokeVersion()));
    }
    private Set<UUID> eligible(List<UUID> ids){
        Set<UUID> result=new HashSet<>();
        for(UUID id:ids.stream().distinct().sorted().toList())
            if(repository.asset(id,true).filter(a->a.state().linkable()).isPresent())result.add(id);
        return result;
    }
}
