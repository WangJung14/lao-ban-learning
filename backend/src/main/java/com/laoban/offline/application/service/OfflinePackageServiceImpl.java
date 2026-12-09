package com.laoban.offline.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.audit.application.port.in.AuditService;
import com.laoban.media.application.port.in.PublicMediaService;
import com.laoban.offline.application.port.in.OfflinePackageService;
import com.laoban.offline.application.port.out.OfflinePackageRepository;
import com.laoban.offline.application.port.out.OfflinePackageRepository.Policy;
import com.laoban.offline.domain.OfflinePackageException;
import com.laoban.offline.domain.OfflinePackageException.Kind;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
@Profile("local | test")
@ConditionalOnProperty(name = "offline.package.enabled", havingValue = "true")
public class OfflinePackageServiceImpl implements OfflinePackageService {
    private static final int LIMIT = 32 * 1024 * 1024;
    private final OfflinePackageRepository repository;
    private final AuditService audit;
    private final PublicMediaService media;
    private final ObjectMapper json;
    private final TransactionTemplate writes;
    private final Semaphore builds = new Semaphore(1);

    public OfflinePackageServiceImpl(
            OfflinePackageRepository repository,
            AuditService audit,
            PublicMediaService media,
            ObjectMapper json,
            PlatformTransactionManager transactions) {
        this.repository = repository;
        this.audit = audit;
        this.media = media;
        this.json = json;
        this.writes = new TransactionTemplate(transactions);
    }

    @Override
    @Transactional
    public RightsStatus rights(UUID actor, UUID asset) {
        audit.requireAdmin(actor);
        return repository.rights(asset);
    }

    @Override
    @Transactional
    public Rights decide(
            UUID actor, UUID asset, long version, UUID expected, boolean allowed, String evidence) {
        audit.requireAdmin(actor);
        if (version < 1
                || evidence == null
                || evidence.isBlank()
                || evidence.length() > 2000
                || evidence.codePoints().anyMatch(Character::isISOControl))
            throw fail(Kind.INVALID, "Invalid offline rights decision");
        var result = repository.decide(actor, asset, version, expected, allowed, evidence.strip());
        audit.record(
                actor,
                "OFFLINE_MEDIA_RIGHTS_DECIDED",
                "MEDIA_ASSET",
                asset,
                expected,
                result,
                "Offline permission decision");
        return result;
    }

    @Override
    public Metadata build(UUID actor, UUID release) {
        writes.executeWithoutResult(s -> audit.requireAdmin(actor));
        if (!builds.tryAcquire()) throw fail(Kind.UNAVAILABLE, "Package builder busy");
        try {
            var policy = requiredPolicy(release);
            var existing = repository.existing(release, policy.rightsDigest());
            if (existing.isPresent()) {
                verifyCurrent(actor, existing.get());
                var previous = existing.get();
                var artifact =
                        repository
                                .artifact(previous.packageId())
                                .orElseThrow(OfflinePackageServiceImpl::missing);
                if (validArtifact(previous, artifact)) {
                    verifyAdminCurrent(actor, previous);
                    return previous;
                }
                writes.executeWithoutResult(
                        status -> {
                            audit.requireAdmin(actor);
                            if (!policy.equals(requiredPolicy(release)))
                                throw fail(Kind.CONFLICT, "Offline policy changed");
                            if (!repository.discardCorrupt(
                                    previous.packageId(),
                                    policy.rightsDigest(),
                                    previous.archiveSha256()))
                                throw fail(Kind.CONFLICT, "Package changed; retry build");
                            audit.record(
                                    actor,
                                    "OFFLINE_PACKAGE_CORRUPT_DISCARDED",
                                    "RELEASE",
                                    release,
                                    Map.of("packageId", previous.packageId()),
                                    null,
                                    "Corrupt archive verified by database checksum");
                        });
            }
            var snapshot = repository.snapshot(release);
            if (!policy.equals(snapshot.policy()))
                throw fail(Kind.CONFLICT, "Offline policy changed");
            var files = new TreeMap<String, byte[]>(snapshot.entries());
            long total = files.values().stream().mapToLong(b -> b.length).sum();
            for (var asset : policy.assets()) {
                String extension =
                        switch (asset.format()) {
                            case "MP3" -> "mp3";
                            case "PNG" -> "png";
                            case "JPEG" -> "jpg";
                            case "WEBP" -> "webp";
                            case "HANZI_WRITER_JSON" -> "json";
                            default -> throw fail(Kind.CONFLICT, "Unsupported media format");
                        };
                String path = "media/" + asset.sha256() + "." + extension;
                if (asset.size() < 1 || !asset.sha256().matches("[a-f0-9]{64}"))
                    throw fail(Kind.CONFLICT, "Invalid media descriptor");
                // Even assets sharing bytes require their own offline decision; byte dedup follows
                // policy validation.
                if (files.containsKey(path)) {
                    if (files.get(path).length != asset.size())
                        throw fail(Kind.CONFLICT, "Media size mismatch");
                    continue;
                }
                total = Math.addExact(total, asset.size());
                if (total > LIMIT) throw fail(Kind.UNAVAILABLE, "Package exceeds local size limit");
                var content = media.content(asset.id());
                if (!asset.format().equals(content.format().name())
                        || !asset.sha256().equals(content.sha256())
                        || content.bytes().length != asset.size()
                        || !asset.sha256().equals(sha(content.bytes())))
                    throw fail(Kind.CONFLICT, "Media changed or invalid");
                files.put(path, content.bytes());
            }
            if (total > LIMIT) throw fail(Kind.UNAVAILABLE, "Package exceeds local size limit");
            UUID id = UUID.randomUUID();
            Instant created = Instant.now();
            var manifest = manifest(policy, id, created, files);
            byte[] archive = zip(files, manifest);
            var metadata =
                    new Metadata(
                            id,
                            release,
                            sha(archive),
                            archive.length,
                            manifest,
                            "/api/v1/offline/packages/" + id + "/content");
            Metadata saved =
                    Objects.requireNonNull(
                            writes.execute(
                                    s -> {
                                        audit.requireAdmin(actor);
                                        if (!policy.equals(requiredPolicy(release)))
                                            throw fail(Kind.CONFLICT, "Offline policy changed");
                                        var result =
                                                repository.save(policy, metadata, created, archive);
                                        if (result.packageId().equals(id))
                                            audit.record(
                                                    actor,
                                                    "OFFLINE_PACKAGE_BUILT",
                                                    "RELEASE",
                                                    release,
                                                    null,
                                                    Map.of(
                                                            "packageId",
                                                            id,
                                                            "sha256",
                                                            metadata.archiveSha256(),
                                                            "sizeBytes",
                                                            archive.length),
                                                    "Verified offline package");
                                        return result;
                                    }));
            verifyArtifact(
                    saved,
                    repository
                            .artifact(saved.packageId())
                            .orElseThrow(OfflinePackageServiceImpl::missing));
            verifyAdminCurrent(actor, saved);
            return saved;
        } finally {
            builds.release();
        }
    }

    @Override
    public Metadata current(UUID actor, UUID level) {
        requireUser(actor);
        UUID release =
                repository.activeRelease(level).orElseThrow(OfflinePackageServiceImpl::missing);
        var policy = requiredPolicy(release);
        var m =
                repository
                        .existing(release, policy.rightsDigest())
                        .orElseThrow(OfflinePackageServiceImpl::missing);
        verifyCurrent(actor, m);
        return m;
    }

    @Override
    public Artifact download(UUID actor, UUID id) {
        requireUser(actor);
        var metadata = repository.metadata(id).orElseThrow(OfflinePackageServiceImpl::missing);
        verifyCurrent(actor, metadata);
        var artifact = repository.artifact(id).orElseThrow(OfflinePackageServiceImpl::missing);
        verifyArtifact(metadata, artifact);
        verifyCurrent(actor, metadata);
        return artifact;
    }

    private void verifyAdminCurrent(UUID actor, Metadata m) {
        writes.executeWithoutResult(
                s -> {
                    audit.requireAdmin(actor);
                    verifyCurrent(actor, m);
                });
    }

    private static void verifyArtifact(Metadata metadata, Artifact artifact) {
        if (!validArtifact(metadata, artifact))
            throw fail(Kind.UNAVAILABLE, "Package integrity verification failed");
    }

    private static boolean validArtifact(Metadata metadata, Artifact artifact) {
        return artifact.bytes().length == metadata.sizeBytes()
                && artifact.bytes().length <= LIMIT
                && sha(artifact.bytes()).equals(metadata.archiveSha256());
    }

    private void verifyCurrent(UUID actor, Metadata m) {
        requireUser(actor);
        var policy = requiredPolicy(m.releaseId());
        if (repository.storedRights(m.packageId()).filter(policy.rightsDigest()::equals).isEmpty())
            throw missing();
    }

    private void requireUser(UUID actor) {
        if (!repository.activeUser(actor)) throw fail(Kind.FORBIDDEN, "Active account required");
    }

    private Policy requiredPolicy(UUID release) {
        return repository.policy(release).orElseThrow(OfflinePackageServiceImpl::missing);
    }

    private Map<String, Object> manifest(
            Policy p, UUID id, Instant created, TreeMap<String, byte[]> files) {
        var entries = new ArrayList<Map<String, Object>>();
        files.forEach(
                (path, bytes) -> {
                    String format =
                            path.startsWith("media/")
                                    ? switch (path.substring(path.lastIndexOf('.') + 1)) {
                                        case "mp3" -> "MP3";
                                        case "png" -> "PNG";
                                        case "jpg" -> "JPEG";
                                        case "webp" -> "WEBP";
                                        case "json" -> "HANZI_WRITER_JSON";
                                        default ->
                                                throw fail(Kind.CONFLICT, "Invalid entry format");
                                    }
                                    : "JSON";
                    entries.add(
                            new TreeMap<>(
                                    Map.of(
                                            "path",
                                            path,
                                            "format",
                                            format,
                                            "sizeBytes",
                                            bytes.length,
                                            "sha256",
                                            sha(bytes))));
                });
        var r = p.release();
        return new TreeMap<>(
                Map.of(
                        "schemaVersion",
                        1,
                        "packageId",
                        id.toString(),
                        "levelId",
                        r.level().toString(),
                        "releaseId",
                        r.id().toString(),
                        "contentVersion",
                        r.version(),
                        "contentDigest",
                        r.digest(),
                        "createdAt",
                        created.toString(),
                        "counts",
                        new TreeMap<>(
                                Map.of(
                                        "words",
                                        r.words(),
                                        "characters",
                                        r.characters(),
                                        "links",
                                        r.links())),
                        "entries",
                        entries));
    }

    private byte[] zip(TreeMap<String, byte[]> files, Map<String, Object> manifest) {
        try {
            var buffer =
                    new ByteArrayOutputStream() {
                        @Override
                        public synchronized void write(byte[] b, int off, int len) {
                            if ((long) count + len > LIMIT)
                                throw fail(Kind.UNAVAILABLE, "Archive exceeds local size limit");
                            super.write(b, off, len);
                        }

                        @Override
                        public synchronized void write(int b) {
                            if (count >= LIMIT)
                                throw fail(Kind.UNAVAILABLE, "Archive exceeds local size limit");
                            super.write(b);
                        }
                    };
            byte[] header = json.writeValueAsBytes(manifest);
            if (files.values().stream().mapToLong(b -> b.length).sum() + header.length > LIMIT)
                throw fail(Kind.UNAVAILABLE, "Package exceeds local size limit");
            try (var zip = new ZipOutputStream(buffer)) {
                entry(zip, "manifest.json", header);
                for (var e : files.entrySet()) entry(zip, e.getKey(), e.getValue());
            }
            return buffer.toByteArray();
        } catch (java.io.IOException e) {
            throw fail(Kind.UNAVAILABLE, "Package build failed");
        }
    }

    private static void entry(ZipOutputStream zip, String name, byte[] bytes)
            throws java.io.IOException {
        var e = new ZipEntry(name);
        e.setTime(315532800000L);
        zip.putNextEntry(e);
        zip.write(bytes);
        zip.closeEntry();
    }

    private static String sha(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static OfflinePackageException missing() {
        return fail(Kind.NOT_FOUND, "Offline package not available");
    }

    private static OfflinePackageException fail(Kind kind, String message) {
        return new OfflinePackageException(kind, message);
    }
}
