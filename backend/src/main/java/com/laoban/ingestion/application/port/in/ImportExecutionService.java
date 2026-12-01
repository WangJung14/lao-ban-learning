package com.laoban.ingestion.application.port.in;
import java.util.Optional;
import java.util.UUID;
public interface ImportExecutionService {
    record Claim(UUID jobId,UUID claimId){}
    Optional<Claim> claim();
    void execute(Claim claim);
    void fail(Claim claim,String reason);
    boolean expireExhausted();
}
