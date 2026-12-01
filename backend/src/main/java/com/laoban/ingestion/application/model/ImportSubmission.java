package com.laoban.ingestion.application.model;
import java.util.*;
public record ImportSubmission(UUID draftId,String schemaVersion,String mode,String sourceName,String licenseReference,List<String> rawItems) {
    public ImportSubmission { rawItems=List.copyOf(rawItems); }
}
