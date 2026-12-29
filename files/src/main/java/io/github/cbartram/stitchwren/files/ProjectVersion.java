// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import java.io.BufferedInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Which version made a project, asked before anything else about the file. A later version may have other limits, other
 * names and other values than this one, so only what keeps memory and time in bounds applies here.
 */
enum ProjectVersion {
    /** A project of a version that this app can read. */
    KNOWN,
    /** A later version made it. */
    NEWER,
    /** It can't be told, such as for a damaged file or one that isn't a project. */
    UNKNOWN;

    /** What may be unpacked while looking for the version. The bytes are thrown away as they come. */
    private static final long MOST_UNPACKED = 1L << 30;

    private static final JsonMapper MAPPER = JsonMapper.builder(JsonFactory.builder()
                    .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(1000).build())
                    .enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
                    .build())
            .build();

    /** @throws IOException if the file itself couldn't be read, which says nothing about what it holds */
    static ProjectVersion of(InputStream content) throws IOException {
        Watched file = new Watched(content);
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(file), StandardCharsets.UTF_8)) {
            byte[] unused = new byte[64 * 1024];
            long left = MOST_UNPACKED;
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().equals(ProjectZip.DOCUMENT)) {
                    return described(new Bounded(zip, left));
                }
                for (int read = zip.read(unused); read >= 0; read = zip.read(unused)) {
                    left -= read;
                    if (left < 0) {
                        return UNKNOWN;
                    }
                }
            }
            return UNKNOWN;
        } catch (IOException | RuntimeException | StackOverflowError | OutOfMemoryError e) {
            if (file.failure != null) {
                throw file.failure;
            }
            return UNKNOWN;
        }
    }

    /** What the start of {@code document.json} says, read only as far as it takes. */
    private static ProjectVersion described(InputStream json) {
        try (JsonParser parser = MAPPER.createParser(json)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                return UNKNOWN;
            }
            boolean project = false;
            boolean readable = false;
            while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                String name = parser.currentName();
                JsonToken value = parser.nextToken();
                if (name.equals("schemaVersion") && value == JsonToken.VALUE_NUMBER_INT) {
                    BigInteger version = parser.getBigIntegerValue();
                    if (version.compareTo(BigInteger.valueOf(ProjectFiles.SCHEMA_VERSION)) > 0) {
                        return NEWER;
                    }
                    readable = version.signum() > 0;
                } else if (name.equals("format") && value == JsonToken.VALUE_STRING) {
                    project = parser.getString().equals(ProjectJson.FORMAT);
                } else {
                    parser.skipChildren();
                }
                if (project && readable) {
                    return KNOWN;
                }
            }
            return UNKNOWN;
        }
    }

    /** Remembers whether reading the file failed, which is something else than a file that makes no sense. */
    private static final class Watched extends FilterInputStream {
        private IOException failure;

        private Watched(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            try {
                return super.read();
            } catch (IOException e) {
                failure = e;
                throw e;
            }
        }

        @Override
        public int read(byte[] into, int from, int length) throws IOException {
            try {
                return super.read(into, from, length);
            } catch (IOException e) {
                failure = e;
                throw e;
            }
        }
    }

    /** Ends with a failure after this many bytes. */
    private static final class Bounded extends FilterInputStream {
        private long left;

        private Bounded(InputStream in, long most) {
            super(in);
            left = most;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] into, int from, int length) throws IOException {
            int read = super.read(into, from, length);
            left -= Math.max(0, read);
            if (left < 0) {
                throw new IOException("Too much to look through");
            }
            return read;
        }
    }
}
