package com.laoban.content.domain;
import java.util.UUID;
public record WordCharacterLink(UUID characterId,int characterRevisionNo,int position,String reading) {}
