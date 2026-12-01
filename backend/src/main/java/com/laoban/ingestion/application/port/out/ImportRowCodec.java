package com.laoban.ingestion.application.port.out;
import com.laoban.ingestion.application.model.ImportRow;
public interface ImportRowCodec { ImportRow decode(String raw); }
