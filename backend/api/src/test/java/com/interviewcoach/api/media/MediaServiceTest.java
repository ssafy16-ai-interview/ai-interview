package com.interviewcoach.api.media;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32C;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class MediaServiceTest {
    private final String owner = UUID.randomUUID().toString();
    private final String other = UUID.randomUUID().toString();
    private final String mediaId = UUID.randomUUID().toString();
    private final String round = UUID.randomUUID().toString();
    private final MediaMapper mapper = mock(MediaMapper.class);
    private final MediaStorage storage = mock(MediaStorage.class);
    private final MediaService service = new MediaService(mapper, storage, event -> {});

    @Test
    void verifiesEveryChunkBeforeSavingOneOriginal() throws Exception {
        var first = new byte[] {1, 2};
        var last = new byte[] {3, 4};
        String firstHash = hash(first);
        String lastHash = hash(last);
        var firstChunk = new MediaMapper.Chunk(0, "first", firstHash, 2);
        var lastChunk = new MediaMapper.Chunk(1, "last", lastHash, 2);
        var manifest = new MediaService.Manifest(2, 1200, List.of(
            new MediaService.ManifestChunk(0, firstHash), new MediaService.ManifestChunk(1, lastHash)));
        when(mapper.lockUser(owner)).thenReturn(owner);
        when(mapper.recordingAllowed(owner)).thenReturn(true);
        when(mapper.findOwned(mediaId, owner)).thenReturn(asset("UPLOADING", null));
        when(mapper.chunks(mediaId)).thenReturn(List.of(lastChunk));

        assertThatThrownBy(() -> service.complete(owner, mediaId, manifest))
            .isInstanceOfSatisfying(MediaService.Failure.class, e -> assertThat(e.code).isEqualTo("MANIFEST_CONFLICT"));
        verifyNoInteractions(storage);

        byte[] assembled = {1, 2, 3, 4};
        when(mapper.chunks(mediaId)).thenReturn(List.of(firstChunk, lastChunk));
        when(storage.openChunk("first")).thenReturn(new ByteArrayInputStream(first));
        when(storage.openChunk("last")).thenReturn(new ByteArrayInputStream(last));
        doAnswer(call -> {
            Path file = call.getArgument(2);
            assertThat(Files.readAllBytes(file)).containsExactly(assembled);
            var crc32c = new CRC32C();
            crc32c.update(assembled);
            assertThat((long) call.getArgument(3)).isEqualTo(crc32c.getValue());
            return null;
        }).when(storage).putOriginal(eq("originals/" + mediaId + ".webm"), eq("video/webm"), any(), anyLong());

        assertThat(service.complete(owner, mediaId, manifest)).isEqualTo(new MediaService.Saved(mediaId, "READY", 4, 1200));
        var hash = ArgumentCaptor.forClass(String.class);
        verify(mapper).ready(eq(mediaId), eq("originals/" + mediaId + ".webm"), eq(4L), eq(1200), eq(hash(assembled)), hash.capture(), eq(2));
        when(mapper.findOwned(mediaId, owner)).thenReturn(asset("READY", hash.getValue()));
        assertThat(service.complete(owner, mediaId, manifest).size_bytes()).isEqualTo(4);
        verify(storage, times(1)).putOriginal(any(), any(), any(), anyLong());
    }

    @Test
    void checksOwnershipAndDoesNotWriteDuplicateOrCorruptChunks() throws Exception {
        var bytes = new byte[] {1, 2, 3};
        String hash = hash(bytes);
        when(mapper.lockUser(owner)).thenReturn(owner);
        when(mapper.recordingAllowed(owner)).thenReturn(true);
        when(mapper.findOwned(mediaId, owner)).thenReturn(asset("UPLOADING", null));
        assertThatThrownBy(() -> service.receiveChunk(other, mediaId, 0, hash, new ByteArrayInputStream(bytes)))
            .isInstanceOfSatisfying(MediaService.Failure.class, e -> assertThat(e.status).isEqualTo(404));
        assertThatThrownBy(() -> service.receiveChunk(owner, mediaId, 0, hash, new ByteArrayInputStream(new byte[] {9})))
            .isInstanceOfSatisfying(MediaService.Failure.class, e -> assertThat(e.code).isEqualTo("CHECKSUM_MISMATCH"));
        when(mapper.chunks(mediaId)).thenReturn(List.of(new MediaMapper.Chunk(0, "original-chunk", hash, bytes.length)));
        var validated = service.receiveChunk(owner, mediaId, 0, hash, new ByteArrayInputStream(bytes));
        assertThat(service.put(owner, mediaId, 0, hash, validated).duplicate()).isTrue();
        verifyNoInteractions(storage);
    }

    private MediaMapper.Asset asset(String status, String manifestHash) {
        var expires = LocalDateTime.now(ZoneOffset.UTC).plusDays(1);
        return new MediaMapper.Asset(mediaId, round, status, "video/webm", null, 4, 1200, manifestHash, 2, expires, expires,
            30, "FINALIZING");
    }

    private static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
