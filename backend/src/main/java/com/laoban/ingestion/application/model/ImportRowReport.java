package com.laoban.ingestion.application.model;
import com.laoban.ingestion.domain.ImportDiagnostic;
import java.util.List;
public record ImportRowReport(int row,List<ImportDiagnostic> errors,List<ImportDiagnostic> warnings) {}
