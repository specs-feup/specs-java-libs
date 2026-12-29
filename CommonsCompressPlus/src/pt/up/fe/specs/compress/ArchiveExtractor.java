/**
 * Copyright 2026 SPeCS.
 * <p>
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on
 * an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package pt.up.fe.specs.compress;

import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.function.UnaryOperator;

/**
 * Extracts .zip, .tar.xz and .tar.zst archives, choosing the format by the file extension.
 *
 * <p>Fails on entries with unsafe paths, on links and other special files, and on files that already exist with
 * different contents. File permissions are not kept. A failed extraction can leave files behind, so extract to a
 * temporary folder when that matters.</p>
 */
public final class ArchiveExtractor {

    private static final int UNIX_FILE_TYPE_MASK = 0170000;
    private static final int UNIX_REGULAR_FILE = 0100000;

    private ArchiveExtractor() {
    }

    /**
     * Extracts all entries of the archive.
     */
    public static void extract(File archive, Path destination) throws IOException {
        extract(archive, destination, UnaryOperator.identity());
    }

    /**
     * Extracts the entries selected by a function that receives the path of each entry, without a trailing slash, and
     * returns its path inside the destination, or null to skip it. Paths of skipped entries must also be safe.
     */
    public static void extract(File archive, Path destination, UnaryOperator<String> pathMapper) throws IOException {
        Files.createDirectories(destination);

        var name = archive.getName();
        if (name.endsWith(".zip")) {
            extractZip(archive, destination, pathMapper);
            return;
        }

        try (var input = new BufferedInputStream(Files.newInputStream(archive.toPath()))) {
            if (name.endsWith(".tar.xz")) {
                extractTar(new XZCompressorInputStream(input), destination, pathMapper);
            } else if (name.endsWith(".tar.zst")) {
                extractTar(new ZstdCompressorInputStream(input), destination, pathMapper);
            } else {
                throw new IOException("Unsupported archive format: '" + archive + "'");
            }
        }
    }

    // ZipFile instead of a stream, because only the central directory at the end of the file identifies links.
    private static void extractZip(File archive, Path destination, UnaryOperator<String> pathMapper)
            throws IOException {
        try (var zip = ZipFile.builder().setFile(archive).get()) {
            for (var entry : Collections.list(zip.getEntriesInPhysicalOrder())) {
                var target = prepareTarget(entry, isRegular(entry), destination, pathMapper);
                if (target != null) {
                    try (var input = zip.getInputStream(entry)) {
                        writeFile(input, target);
                    }
                }
            }
        }
    }

    private static void extractTar(InputStream input, Path destination, UnaryOperator<String> pathMapper)
            throws IOException {
        try (var tar = new TarArchiveInputStream(input)) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextEntry()) != null) {
                var target = prepareTarget(entry, isRegular(entry), destination, pathMapper);
                if (target != null) {
                    writeFile(tar, target);
                }
            }
        }
    }

    /**
     * Validates an entry and creates the folders it needs. Returns the file to write, or null if there is none.
     */
    private static Path prepareTarget(ArchiveEntry entry, boolean isRegular, Path destination,
                                      UnaryOperator<String> pathMapper) throws IOException {
        var entryName = entry.getName();
        var mappedName = pathMapper.apply(validatePath(
                entryName.endsWith("/") ? entryName.substring(0, entryName.length() - 1) : entryName));
        if (mappedName == null) {
            return null;
        }

        var target = destination.resolve(validatePath(mappedName));
        if (entry.isDirectory()) {
            Files.createDirectories(target);
            return null;
        }

        if (!isRegular) {
            throw new IOException("Archive entry is not a regular file: '" + entryName + "'");
        }

        Files.createDirectories(target.getParent());
        return target;
    }

    private static boolean isRegular(ZipArchiveEntry entry) {
        // The type is 0 when the archive was not created on Unix.
        var type = entry.getUnixMode() & UNIX_FILE_TYPE_MASK;
        return type == 0 || type == UNIX_REGULAR_FILE;
    }

    // TarArchiveEntry.isFile() is also true for links and devices.
    private static boolean isRegular(TarArchiveEntry entry) {
        return entry.isFile() && !entry.isSymbolicLink() && !entry.isLink() && !entry.isFIFO()
                && !entry.isCharacterDevice() && !entry.isBlockDevice();
    }

    private static String validatePath(String path) throws IOException {
        var hasDrivePrefix = path.length() >= 2 && Character.isLetter(path.charAt(0)) && path.charAt(1) == ':';
        var hasUnsafeSegment = Arrays.stream(path.split("/", -1))
                .anyMatch(segment -> segment.isBlank() || segment.equals(".") || segment.equals(".."));
        if (path.contains("\\") || hasDrivePrefix || hasUnsafeSegment) {
            throw new IOException("Archive contains an unsafe path: '" + path + "'");
        }

        return path;
    }

    private static void writeFile(InputStream input, Path target) throws IOException {
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            Files.copy(input, target);
            return;
        }

        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
                || !Arrays.equals(input.readAllBytes(), Files.readAllBytes(target))) {
            throw new IOException("Archive contains a file that conflicts with '" + target + "'");
        }
    }
}
