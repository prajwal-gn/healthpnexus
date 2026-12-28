package in.healthpnexus.files;

import java.util.Arrays;
import java.util.Optional;

/** Identifies a file by its first bytes; the name and declared type are not trusted. */
enum FileType {
    PDF("application/pdf", new byte[] {'%', 'P', 'D', 'F', '-'}),
    PNG("image/png", new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}),
    JPEG("image/jpeg", new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});

    final String mime;
    private final byte[] start;

    FileType(String mime, byte[] start) {
        this.mime = mime;
        this.start = start;
    }

    static Optional<FileType> detect(byte[] content) {
        return Arrays.stream(values())
                .filter(type -> content.length >= type.start.length
                        && Arrays.equals(content, 0, type.start.length, type.start, 0, type.start.length))
                .findFirst();
    }
}
