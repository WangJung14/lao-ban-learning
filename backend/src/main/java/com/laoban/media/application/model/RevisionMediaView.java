package com.laoban.media.application.model;

import java.util.List;
import java.util.UUID;

public record RevisionMediaView(UUID id,int revisionNo,List<Audio> audio,List<Image> images,List<Stroke> strokeData){
    public record Audio(UUID assetId,String reading,String locale,boolean isDefault){}
    public record Image(UUID assetId,int position,String altText){}
    public record Stroke(UUID assetId,String strokeVersion){}
}
