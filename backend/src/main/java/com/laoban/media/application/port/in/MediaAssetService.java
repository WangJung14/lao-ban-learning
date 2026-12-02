package com.laoban.media.application.port.in;

import com.laoban.media.application.model.AssetView;
import com.laoban.media.application.model.MediaRecords.*;
import com.laoban.media.domain.MediaAssetState;
import java.util.UUID;

public interface MediaAssetService {
    Page<AssetView> list(UUID actor, AssetFilter filter, int page, int size);
    AssetView get(UUID actor, UUID id);
    AssetView.Preview preview(UUID actor, UUID id);
    Page<Reference> references(UUID actor, UUID id, int page, int size);
    AssetView review(UUID actor, UUID id, long version, MediaAssetState.Review decision, String reason);
    AssetView rights(UUID actor, UUID id, long version, MediaAssetState.Rights decision, String reason);
    AssetView archive(UUID actor, UUID id, long version, String reason);
}
