// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.DesignCodecs;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Writes and reads {@code document.json}. The format is in {@code docs/project-format.md}. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class ProjectJson {
    static final String FORMAT = "stitchwren-project";
    static final int MAX_OBJECTS = Document.MOST_OBJECTS;
    static final int MAX_FIXES = 100;
    /** Of all objects together. Each object has a copy of its stitches in the plan. */
    static final long MAX_STITCHES = Document.MOST_STITCHES;

    private static final int MAX_NAME = 1000;
    private static final int MAX_TEXT = 10_000;
    private static final double LARGEST_FIELD_MM = 10_000;
    private static final Pattern SOURCE = Pattern.compile("sources/[0-9]{1,10}\\.(pes|dst)");
    private static final Pattern BLOCK = Pattern.compile("0|[1-9][0-9]{0,5}");
    private static final Pattern COLOR = Pattern.compile("#[0-9A-F]{6}");

    /** Text outside of ASCII is escaped, so that every character of a name comes back, also half of a pair. */
    private static final JsonMapper MAPPER = JsonMapper.builder(JsonFactory.builder()
                    .streamReadConstraints(StreamReadConstraints.builder()
                            .maxNestingDepth(32)
                            .maxStringLength(100_000)
                            .maxNumberLength(100)
                            .build())
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(JsonWriteFeature.ESCAPE_NON_ASCII)
                    .build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    /**
     * The description of a document.
     *
     * @param sources gets the files that the description names, by their names in the ZIP
     */
    static byte[] write(Document document, Map<String, byte[]> sources) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("format", FORMAT);
        root.put("schemaVersion", versionFor(document));
        root.put("lastId", document.lastId());
        if (document.fewerThreadChanges()) {
            root.put("fewerThreadChanges", true);
        }
        ArrayNode objects = root.putArray("objects");
        Map<SourceKey, String> written = new HashMap<>();
        for (DesignObject object : document.objects()) {
            switch (object) {
                case ImportedDesign design -> write(objects.addObject(), design, written, sources);
            }
        }
        ArrayNode fixes = root.putArray("fixes");
        document.fixes().forEach(fix -> write(fixes.addObject(), fix));
        return MAPPER.writer().with(printer()).writeValueAsString(root).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * The lowest schema version that can hold the document, so that older apps open every project that they can. All a
     * document can hold today is part of version 1.
     */
    private static int versionFor(Document document) {
        return 1;
    }

    /** Lines end the same way on every system. */
    private static DefaultPrettyPrinter printer() {
        return new DefaultPrettyPrinter().withObjectIndenter(new DefaultIndenter("  ", "\n"));
    }

    private record SourceKey(String format, FileBytes bytes) {
    }

    private static void write(ObjectNode node, ImportedDesign design, Map<SourceKey, String> written,
                              Map<String, byte[]> sources) {
        SourceFile file = design.file();
        String entry = written.computeIfAbsent(new SourceKey(file.format(), file.bytes()), key -> {
            String name = ProjectZip.SOURCES + design.id().value() + "." + file.format();
            byte[] bytes = new byte[file.bytes().size()];
            file.bytes().read().get(bytes);
            sources.put(name, bytes);
            return name;
        });
        node.put("type", "importedDesign");
        node.put("id", design.id().value());
        node.put("name", file.name());
        node.put("format", file.format());
        node.put("source", entry);
        Transform transform = design.transform();
        ObjectNode place = node.putObject("transform");
        place.put("xMicrons", transform.xMicrons());
        place.put("yMicrons", transform.yMicrons());
        place.put("milliDegrees", transform.milliDegrees());
        place.put("mirrored", transform.mirrored());
        place.put("scale", transform.scale());
        ObjectNode threads = node.putObject("threads");
        new TreeMap<>(design.threads()).forEach((block, thread) -> {
            ObjectNode color = threads.putObject(Integer.toString(block));
            color.put("color", thread.hex());
            color.put("brand", thread.brand());
            color.put("code", thread.code());
            color.put("name", thread.name());
        });
    }

    private static void write(ObjectNode node, Correction fix) {
        switch (fix) {
            case Correction.RemoveEmptyParts _ -> node.put("type", "removeEmptyParts");
            case Correction.FitInField(double width, double height, boolean shrinks) -> {
                node.put("type", "fitInField");
                node.put("widthMm", width);
                node.put("heightMm", height);
                node.put("shrinks", shrinks);
            }
            case Correction.MergeShortStitches _ -> node.put("type", "mergeShortStitches");
            case Correction.SplitLongStitches _ -> node.put("type", "splitLongStitches");
            case Correction.JoinSameThread _ -> node.put("type", "joinSameThread");
        }
    }

    /**
     * The fields of the whole description, once it is clear that this version can read it.
     *
     * @throws NewerProjectException if a later version wrote it
     */
    static JsonFields open(byte[] json) throws DesignFormatException {
        if (json == null) {
            throw ProjectZip.broken("The file is damaged, or it isn't really a project.");
        }
        JsonNode tree;
        try {
            // Only UTF-8 counts: the decoder refuses what isn't, and a parser given text doesn't guess.
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(json)).toString();
            tree = MAPPER.readTree(text);
        } catch (CharacterCodingException | RuntimeException e) {
            throw JsonFields.damaged();
        }
        JsonFields root = new JsonFields(tree);
        if (!root.text("format", MAX_NAME).equals(FORMAT)) {
            throw ProjectZip.broken("The file isn't a Stitchwren project.");
        }
        JsonNode version = root.required("schemaVersion");
        if (!version.isIntegralNumber() || version.bigIntegerValue().signum() <= 0) {
            throw JsonFields.damaged();
        }
        if (!version.canConvertToInt() || version.intValue() > ProjectFiles.SCHEMA_VERSION) {
            throw new NewerProjectException();
        }
        return root;
    }

    /** Reads the document, with the stitches of its sources worked out again. */
    static Document read(JsonFields root, Map<String, byte[]> entries) throws DesignFormatException {
        int lastId = (int) root.whole("lastId", 0, Integer.MAX_VALUE);
        JsonNode objectList = list(root.required("objects"), MAX_OBJECTS);
        JsonNode fixList = list(root.required("fixes"), MAX_FIXES);
        boolean fewerThreadChanges = root.flag("fewerThreadChanges", false);
        root.finish();

        List<DesignObject> objects = new ArrayList<>();
        Map<String, Source> read = new LinkedHashMap<>();
        Set<Integer> ids = new HashSet<>();
        long stitches = 0;
        for (JsonNode node : objectList) {
            ImportedDesign design = design(new JsonFields(node), entries, read);
            if (!ids.add(design.id().value()) || design.id().value() > lastId) {
                throw ProjectZip.broken("The project is damaged: two of its parts have the same number.");
            }
            stitches += design.source().stitchCount();
            if (stitches > MAX_STITCHES) {
                throw ProjectZip.broken("The project has more stitches than Stitchwren can work with.");
            }
            objects.add(design);
        }
        for (String name : entries.keySet()) {
            if (!name.equals(ProjectZip.DOCUMENT) && !name.equals(ProjectZip.PREVIEW) && !read.containsKey(name)) {
                throw ProjectZip.broken("The project holds a file that it has no use for ("
                        + JsonFields.shortened(name) + "). It was left as it is.");
            }
        }
        List<Correction> fixes = new ArrayList<>();
        for (JsonNode node : fixList) {
            fixes.add(fix(new JsonFields(node)));
        }
        return new Document(objects, fixes, fewerThreadChanges, lastId);
    }

    private static JsonNode list(JsonNode node, int most) throws DesignFormatException {
        if (!node.isArray() || node.size() > most) {
            throw JsonFields.damaged();
        }
        return node;
    }

    /** A source that was read, so that objects that share it read it once. */
    private record Source(String format, FileBytes bytes, DecodedDesign design) {
    }

    private static ImportedDesign design(JsonFields object, Map<String, byte[]> entries, Map<String, Source> read)
            throws DesignFormatException {
        if (!object.text("type", MAX_NAME).equals("importedDesign")) {
            throw ProjectZip.broken("The project holds a kind of part that this version of Stitchwren doesn't know. "
                    + "It was left as it is. A newer Stitchwren may open it.");
        }
        ObjectId id = new ObjectId((int) object.whole("id", 1, Integer.MAX_VALUE));
        String name = object.text("name", MAX_NAME);
        String format = object.text("format", MAX_NAME);
        String entry = object.text("source", MAX_NAME);
        Transform transform = transform(new JsonFields(object.required("transform")));
        JsonNode threadList = object.required("threads");
        object.finish();
        if (name.isEmpty()) {
            throw JsonFields.damaged();
        }
        if (!SOURCE.matcher(entry).matches() || !entry.endsWith("." + format)) {
            throw JsonFields.damaged();
        }
        Source source = read.get(entry);
        if (source == null) {
            source = source(name, format, entries.get(entry));
            read.put(entry, source);
        } else if (!source.format().equals(format)) {
            throw JsonFields.damaged();
        }
        DecodedDesign design = source.design();
        return new ImportedDesign(id, new SourceFile(name, format, source.bytes(), design.warnings()), design.plan(),
                transform, threads(threadList, design.plan().blocks().size()));
    }

    private static Source source(String name, String format, byte[] bytes) throws DesignFormatException {
        String design = JsonFields.shortened(name);
        if (bytes == null) {
            throw ProjectZip.broken("The project is incomplete: the design " + design + " is missing in it.");
        }
        DesignCodec codec = DesignCodecs.forFileName("source." + format).orElseThrow(JsonFields::damaged);
        try {
            return new Source(format, FileBytes.of(bytes), codec.read(ByteBuffer.wrap(bytes)));
        } catch (DesignFormatException | RuntimeException e) {
            throw ProjectZip.broken("The design " + design + " in the project is damaged.");
        }
    }

    private static Transform transform(JsonFields node) throws DesignFormatException {
        long farthest = (long) (Transform.FARTHEST_MOVE_MM * 1000);
        Transform transform = new Transform(
                node.whole("xMicrons", -farthest, farthest),
                node.whole("yMicrons", -farthest, farthest),
                (int) node.whole("milliDegrees", 0, 359_999),
                node.flag("mirrored"),
                node.number("scale", Transform.MIN_SCALE, Transform.MAX_SCALE));
        node.finish();
        return transform;
    }

    private static Map<Integer, ThreadColor> threads(JsonNode node, int blocks) throws DesignFormatException {
        if (!node.isObject()) {
            throw JsonFields.damaged();
        }
        Map<Integer, ThreadColor> threads = new HashMap<>();
        for (Map.Entry<String, JsonNode> changed : node.properties()) {
            if (!BLOCK.matcher(changed.getKey()).matches() || Integer.parseInt(changed.getKey()) >= blocks) {
                throw JsonFields.damaged();
            }
            JsonFields thread = new JsonFields(changed.getValue());
            String color = thread.text("color", 7);
            if (!COLOR.matcher(color).matches()) {
                throw JsonFields.damaged();
            }
            threads.put(Integer.parseInt(changed.getKey()), new ThreadColor(Integer.parseInt(color.substring(1), 16),
                    thread.text("name", MAX_TEXT), thread.text("brand", MAX_TEXT), thread.text("code", MAX_TEXT)));
            thread.finish();
        }
        return threads;
    }

    private static Correction fix(JsonFields node) throws DesignFormatException {
        Correction fix = switch (node.text("type", MAX_NAME)) {
            case "removeEmptyParts" -> new Correction.RemoveEmptyParts();
            case "fitInField" -> new Correction.FitInField(node.number("widthMm", 1, LARGEST_FIELD_MM),
                    node.number("heightMm", 1, LARGEST_FIELD_MM), node.flag("shrinks"));
            case "mergeShortStitches" -> new Correction.MergeShortStitches();
            case "splitLongStitches" -> new Correction.SplitLongStitches();
            case "joinSameThread" -> new Correction.JoinSameThread();
            default -> throw ProjectZip.broken("The project holds a fix that this version of Stitchwren doesn't know. "
                    + "It was left as it is. A newer Stitchwren may open it.");
        };
        node.finish();
        return fix;
    }
}
