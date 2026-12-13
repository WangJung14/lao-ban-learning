package com.laoban.learning.api;

import com.laoban.learning.application.port.in.D1AuthoringService;
import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.D1Authoring;
import com.laoban.learning.domain.D1Authoring.Summary;
import com.laoban.learning.domain.D1Editorial;
import com.laoban.learning.domain.LearningValidationException;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Test-only D1 draft authoring, editorial review and invalid diagnostics; no publication/rights
 * routes.
 */
@RestController
@RequestMapping("/api/v2/admin/learning")
@Profile("test")
@ConditionalOnProperty(
        name = {"identity.enabled", "learning.authoring.d1.enabled"},
        havingValue = "true")
public class D1AuthoringController {
    private final D1AuthoringService service;

    public D1AuthoringController(D1AuthoringService service) {
        this.service = service;
    }

    @PostMapping(value = "/levels/{levelId}/drafts", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Summary> create(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String levelId,
            HttpServletRequest request)
            throws IOException {
        return ResponseEntity.status(201)
                .cacheControl(CacheControl.noStore())
                .body(service.create(actor(jwt), id(levelId), body(request)));
    }

    @GetMapping("/drafts/{id}")
    public ResponseEntity<Summary> get(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.get(actor(jwt), id(id)));
    }

    @PostMapping(
            value = "/drafts/{id}/definitions:apply",
            consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Summary> apply(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String id, HttpServletRequest request)
            throws IOException {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.apply(actor(jwt), id(id), body(request)));
    }

    @GetMapping(value = "/drafts/{id}/definitions", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> list(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String id, HttpServletRequest request) {
        Map<String, String[]> query = request.getParameterMap();
        if (!Set.of("collection", "expectedDraftVersion", "limit", "cursor")
                        .containsAll(query.keySet())
                || query.values().stream().anyMatch(v -> v.length != 1))
            throw invalid("Unexpected or repeated query parameter");
        String collection = request.getParameter("collection");
        String version = request.getParameter("expectedDraftVersion");
        String limit = request.getParameter("limit");
        String cursor = request.getParameter("cursor");
        if (collection == null
                || version == null
                || !version.matches("[1-9][0-9]{0,15}")
                || limit != null && !limit.matches("[1-9][0-9]{0,2}")
                || cursor != null && (cursor.isEmpty() || cursor.length() > 1024))
            throw invalid("Invalid page parameters");
        long expected = Long.parseLong(version);
        if (expected > D1Authoring.MAX_REVISION) throw invalid("Invalid draft version");
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        service.list(
                                actor(jwt),
                                id(id),
                                collection,
                                expected,
                                limit == null ? 50 : Integer.parseInt(limit),
                                cursor));
    }

    @PostMapping(value = "/drafts/{id}/reviews", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<D1Editorial.Receipt> review(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String id, HttpServletRequest request)
            throws IOException {
        return ResponseEntity.status(201)
                .cacheControl(CacheControl.noStore())
                .body(service.review(actor(jwt), id(id), body(request)));
    }

    @PostMapping(value="/drafts/{id}/rights",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<D1Editorial.RightsReceipt> rights(@AuthenticationPrincipal Jwt jwt,@PathVariable String id,
                                                           HttpServletRequest request)throws IOException{
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(service.rights(actor(jwt),id(id),body(request)));
    }

    @PostMapping(
            value = "/drafts/{id}/validate",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> validate(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String id, HttpServletRequest request)
            throws IOException {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_JSON)
                .body(service.validate(actor(jwt), id(id), body(request)));
    }

    private static UUID id(String text) {
        if (text == null
                || !text.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw invalid("Invalid UUID");
        return UUID.fromString(text);
    }

    private static Actor actor(Jwt jwt) {
        if (jwt == null)
            throw new LearningValidationException("AUTH_REQUIRED", "Authentication required");
        try {
            return new Actor(
                    id(jwt.getSubject()), id(jwt.getClaimAsString("sid")), id(jwt.getId()));
        } catch (LearningValidationException e) {
            throw new LearningValidationException("AUTH_REQUIRED", "Invalid authenticated session");
        }
    }

    private static byte[] body(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > D1Authoring.MAX_REQUEST_BYTES)
            throw new LearningValidationException("PAYLOAD_TOO_LARGE", "Request exceeds 256 KiB");
        String charset = request.getCharacterEncoding();
        if (charset != null && !charset.equalsIgnoreCase("UTF-8")) throw invalid("UTF-8 required");
        byte[] raw = request.getInputStream().readNBytes(D1Authoring.MAX_REQUEST_BYTES + 1);
        if (raw.length > D1Authoring.MAX_REQUEST_BYTES)
            throw new LearningValidationException("PAYLOAD_TOO_LARGE", "Request exceeds 256 KiB");
        return raw;
    }

    private static LearningValidationException invalid(String message) {
        return new LearningValidationException("INVALID_REQUEST", message);
    }

    @ExceptionHandler(LearningValidationException.class)
    ResponseEntity<D1Problem> rejected(LearningValidationException ex) {
        String code = ex.code();
        return switch (code) {
            case "AUTH_REQUIRED" ->
                    D1Problem.response(401, "AUTH_REQUIRED", "Authentication required");
            case "ADMIN_REQUIRED", "FORBIDDEN" ->
                    D1Problem.response(403, "FORBIDDEN", "Active administrator required");
            case "DRAFT_NOT_FOUND" -> D1Problem.response(404, "NOT_FOUND", "Draft unavailable");
            case "PAYLOAD_TOO_LARGE" -> D1Problem.response(413, code, "Request exceeds 256 KiB");
            case "RIGHTS_STALE","STALE_EVIDENCE" ->
                    D1Problem.response(409, "RIGHTS_STALE", "Media or rights evidence changed");
            case "REVIEW_STALE" ->
                    D1Problem.response(409, code, "Review subject or context changed");
            case "IDEMPOTENCY_CONFLICT" -> D1Problem.response(409, code, "Request ID already used");
            case "STALE_DRAFT_VERSION", "STALE_ITEM", "CATALOG_PIN_STALE", "OPEN_DRAFT_EXISTS" ->
                    D1Problem.response(409, "STALE_VERSION", "Current draft or dependency differs");
            case "INCOMPATIBLE_CLIENT" ->
                    D1Problem.response(409, code, "Requested operation not yet supported");
            case "INVALID_CONTENT" -> D1Problem.response(422, code, "Author content rejected");
            default -> D1Problem.response(400, "INVALID_REQUEST", "Invalid authoring request");
        };
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<D1Problem> constraint(DataIntegrityViolationException ex) {
        return D1Problem.response(409, "STALE_VERSION", "Database constraint rejected the write");
    }

    @ExceptionHandler(TransientDataAccessException.class)
    ResponseEntity<D1Problem> busy(TransientDataAccessException ex) {
        return D1Problem.response(503, "BUSY", "Authoring transaction unavailable");
    }

    @ExceptionHandler(IOException.class)
    ResponseEntity<D1Problem> readFailed(IOException ex) {
        return D1Problem.response(400, "INVALID_REQUEST", "Request body unavailable");
    }
}
