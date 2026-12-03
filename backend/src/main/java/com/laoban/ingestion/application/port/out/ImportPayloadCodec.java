package com.laoban.ingestion.application.port.out;
import com.laoban.ingestion.application.model.ImportSubmission;
public interface ImportPayloadCodec { ImportSubmission decode(byte[] payload); }
