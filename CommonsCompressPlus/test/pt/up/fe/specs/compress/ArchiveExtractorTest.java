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

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream;
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveExtractorTest {

    @TempDir
    Path tempFolder;

    private record Entry(String name, String contents, boolean isSymlink) {
        Entry(String name, String contents) {
            this(name, contents, false);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "a.zip", "a.tar.xz", "a.tar.zst" })
    void extractsFilesAndFolders(String filename) throws IOException {
        var output = extract(filename, new Entry("empty/", ""), new Entry("root/file.txt", "text"));

        assertTrue(Files.isDirectory(output.resolve("empty")));
        assertEquals("text", Files.readString(output.resolve("root/file.txt")));
    }

    @Test
    void mapperRenamesAndSkipsEntries() throws IOException {
        var archive = writeArchive("a.zip", new Entry("root/keep.txt", "keep"), new Entry("root/skip.txt", "skip"),
                new Entry("root/link", "target", true));
        var output = tempFolder.resolve("out");
        ArchiveExtractor.extract(archive.toFile(), output,
                path -> path.equals("root/keep.txt") ? "renamed.txt" : null);

        try (var files = Files.list(output)) {
            assertEquals(1, files.count());
        }
        assertEquals("keep", Files.readString(output.resolve("renamed.txt")));
        assertThrows(IOException.class,
                () -> ArchiveExtractor.extract(archive.toFile(), output, path -> "../" + path));
    }

    @ParameterizedTest
    @ValueSource(strings = { "../escape", "root/../../escape", "/escape", "C:/escape", "root\\..\\escape", "a//b",
            "./a" })
    void rejectsUnsafePaths(String path) throws IOException {
        for (var filename : new String[] { "a.zip", "a.tar.xz", "a.tar.zst" }) {
            assertThrows(IOException.class, () -> extract(filename, new Entry(path, "escape")), filename);
        }
        assertFalse(Files.exists(tempFolder.resolve("escape")));
    }

    @ParameterizedTest
    @ValueSource(strings = { "a.zip", "a.tar.xz", "a.tar.zst" })
    void rejectsLinks(String filename) {
        assertThrows(IOException.class, () -> extract(filename, new Entry("link", "target", true)));
    }

    @Test
    void acceptsIdenticalFilesAndRejectsConflicts() throws IOException {
        var output = extract("a.zip", new Entry("file", "same"));
        extract("same.tar.xz", new Entry("file", "same"));
        assertThrows(IOException.class, () -> extract("other.tar.xz", new Entry("file", "other")));
        assertThrows(IOException.class, () -> extract("nested.tar.xz", new Entry("file/child", "child")));

        assertEquals("same", Files.readString(output.resolve("file")));
    }

    @Test
    void rejectsUnsupportedFormat() throws IOException {
        var archive = Files.createFile(tempFolder.resolve("a.rar"));
        assertThrows(IOException.class, () -> ArchiveExtractor.extract(archive.toFile(), tempFolder.resolve("out")));
    }

    private Path extract(String filename, Entry... entries) throws IOException {
        var output = tempFolder.resolve("out");
        ArchiveExtractor.extract(writeArchive(filename, entries).toFile(), output);
        return output;
    }

    private Path writeArchive(String filename, Entry... entries) throws IOException {
        var archive = tempFolder.resolve(filename);
        if (filename.endsWith(".zip")) {
            try (var zip = new ZipArchiveOutputStream(archive.toFile())) {
                for (var entry : entries) {
                    var zipEntry = new ZipArchiveEntry(entry.name());
                    if (entry.isSymlink()) {
                        zipEntry.setUnixMode(0120777);
                    }
                    zip.putArchiveEntry(zipEntry);
                    zip.write(entry.contents().getBytes(StandardCharsets.UTF_8));
                    zip.closeArchiveEntry();
                }
            }
            return archive;
        }

        var output = Files.newOutputStream(archive);
        try (var tar = new TarArchiveOutputStream(filename.endsWith(".xz")
                ? new XZCompressorOutputStream(output)
                : new ZstdCompressorOutputStream(output))) {
            for (var entry : entries) {
                var tarEntry = entry.isSymlink()
                        ? new TarArchiveEntry(entry.name(), TarConstants.LF_SYMLINK)
                        : new TarArchiveEntry(entry.name(), true);
                var contents = entry.contents().getBytes(StandardCharsets.UTF_8);
                if (entry.isSymlink()) {
                    tarEntry.setLinkName(entry.contents());
                } else {
                    tarEntry.setSize(contents.length);
                }
                tar.putArchiveEntry(tarEntry);
                if (!entry.isSymlink()) {
                    tar.write(contents);
                }
                tar.closeArchiveEntry();
            }
        }
        return archive;
    }
}
