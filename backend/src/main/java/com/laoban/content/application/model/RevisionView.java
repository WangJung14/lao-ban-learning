package com.laoban.content.application.model;
import com.laoban.content.domain.*;
import java.util.*;
public record RevisionView(WordRevision revision,List<WordCharacterLink> characters,boolean published,boolean currentDraft) {}
