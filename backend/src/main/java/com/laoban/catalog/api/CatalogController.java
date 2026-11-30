package com.laoban.catalog.api;

import com.laoban.catalog.api.CatalogDtos.*;
import com.laoban.catalog.infrastructure.CatalogReadRepository;
import com.laoban.catalog.application.SearchNormalizer;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class CatalogController {
    private final CatalogReadRepository catalog;
    public CatalogController(CatalogReadRepository catalog){this.catalog=catalog;}
    @GetMapping("/levels") public List<Level> levels(){return catalog.levels();}
    @GetMapping("/levels/{id}") public Level level(@PathVariable UUID id){
        return catalog.level(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Level not found"));
    }
    @GetMapping("/topics") public List<Topic> topics(@RequestParam UUID levelId){
        return catalog.topics(levelId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Level not found"));
    }
    @GetMapping("/words") public Page words(@RequestParam(defaultValue="") String keyword,
        @RequestParam(required=false) UUID levelId,@RequestParam(required=false) UUID topicId,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        if(page<0 || page>10000 || size<1 || size>100 || keyword.length()>100 || (!keyword.isBlank() && SearchNormalizer.normalize(keyword).isBlank()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid pagination or keyword");
        return catalog.words(keyword.strip(),levelId,topicId,page,size);
    }
    @GetMapping("/words/{id}") public WordDetail detail(@PathVariable UUID id){
        return catalog.detail(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Word not found"));
    }
}
