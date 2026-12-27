package com.example.csvbatch.blueprint;

import org.snakeyaml.engine.v2.api.ConstructNode;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.composer.Composer;
import org.snakeyaml.engine.v2.constructor.StandardConstructor;
import org.snakeyaml.engine.v2.events.CollectionStartEvent;
import org.snakeyaml.engine.v2.events.Event;
import org.snakeyaml.engine.v2.events.ImplicitTuple;
import org.snakeyaml.engine.v2.events.NodeEvent;
import org.snakeyaml.engine.v2.events.ScalarEvent;
import org.snakeyaml.engine.v2.exceptions.DuplicateKeyException;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import org.snakeyaml.engine.v2.nodes.Tag;
import org.snakeyaml.engine.v2.parser.ParserImpl;
import org.snakeyaml.engine.v2.resolver.ScalarResolver;
import org.snakeyaml.engine.v2.common.ScalarStyle;
import org.snakeyaml.engine.v2.scanner.ScannerImpl;
import org.snakeyaml.engine.v2.scanner.StreamReader;
import org.snakeyaml.engine.v2.tokens.DirectiveToken;
import org.snakeyaml.engine.v2.tokens.ScalarToken;
import org.snakeyaml.engine.v2.tokens.Token;
import org.snakeyaml.engine.v2.schema.Schema;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.BitSet;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Pattern;

/** Engine parsing with the scalar and mapping rules of the original blueprint format. */
final class BlueprintYaml {
    private static final int MAX_BYTES = 256 * 1024;
    private static final int MAX_DEPTH = 20;
    private static final String TAG_PREFIX = "tag:yaml.org,2002:";
    private static final Tag TIMESTAMP = new Tag(TAG_PREFIX + "timestamp");
    private static final Tag BINARY = new Tag(TAG_PREFIX + "binary");
    private static final Tag PAIRS = new Tag(TAG_PREFIX + "pairs");
    private static final Tag OMAP = new Tag(TAG_PREFIX + "omap");
    private static final Set<Tag> STANDARD_TAGS = Set.of(Tag.STR, Tag.NULL, Tag.BOOL, Tag.INT, Tag.FLOAT,
        Tag.MAP, Tag.SEQ, Tag.MERGE, Tag.SET, OMAP, TIMESTAMP, BINARY, PAIRS);

    private static final Map<String, Boolean> BOOLEANS = Map.of(
        "yes", true, "no", false, "true", true, "false", false, "on", true, "off", false);
    private static final Pattern BOOLEAN = Pattern.compile("yes|Yes|YES|no|No|NO|true|True|TRUE|false|False|FALSE|on|On|ON|off|Off|OFF");
    private static final Pattern INTEGER = Pattern.compile(
        "[-+]?(?:0b_*[01][01_]*|0_*[0-7][0-7_]*|0|[1-9][0-9_]*|0x_*[0-9a-fA-F][0-9a-fA-F_]*|[1-9][0-9_]*(?::[0-5]?[0-9])+)");
    private static final Pattern FLOAT = Pattern.compile(
        "[-+]?(?:[0-9][0-9_]*\\.[0-9_]*(?:[eE][-+]?[0-9]+)?|[0-9][0-9_]*[eE][-+]?[0-9]+|"
            + "\\.[0-9_]+(?:[eE][-+]?[0-9]+)?|[0-9][0-9_]*(?::[0-5]?[0-9])+\\.[0-9_]*|\\.(?:inf|Inf|INF))|\\.(?:nan|NaN|NAN)");
    private static final Pattern NULL = Pattern.compile("~|null|Null|NULL| |^$");
    private static final String DATE = "([0-9]{4})-([0-9]{1,2})-([0-9]{1,2})";
    private static final String TIME = "(?:[Tt]|[ \\t]+)([0-9]{1,2}):([0-9]{2}):([0-9]{2})(?:\\.([0-9]*))?"
        + "(?:[ \\t]*(?:Z|([-+][0-9]{1,2})(?::([0-9]{2}))?))?";
    private static final Pattern IMPLICIT_TIMESTAMP = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}|" + DATE + TIME);
    private static final Pattern EXPLICIT_TIMESTAMP = Pattern.compile(DATE + "(?:" + TIME + ")?");

    private static final LoadSettings SETTINGS = LoadSettings.builder()
        .setAllowDuplicateKeys(false)
        .setAllowNonScalarKeys(true)
        .setMaxAliasesForCollections(0)
        // The original input is bounded separately; a two-character legacy escape
        // can become a six-character Engine escape.
        .setCodePointLimit(3 * MAX_BYTES)
        .setVersionFunction(version -> {
            if (version.getMajor() != 1) {
                throw new YamlEngineException("found incompatible YAML document (version 1.* is required)");
            }
            return version;
        })
        .setSchema(new Schema() {
            @Override
            public ScalarResolver getScalarResolver() {
                return BlueprintYaml::resolve;
            }

            @Override
            public Map<Tag, ConstructNode> getSchemaTagConstructors() {
                return Map.of();
            }
        })
        .build();

    private BlueprintYaml() { }

    static Object read(Path path) throws IOException {
        if (Files.size(path) > MAX_BYTES) {
            throw new IllegalArgumentException("Blueprint exceeds 256 KiB");
        }
        byte[] bytes;
        try (var input = Files.newInputStream(path)) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("Blueprint exceeds 256 KiB");
        }
        // A decoder (rather than new String) preserves strict UTF-8 validation.
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        // YAML 1.1 excludes raw DEL and C1 controls other than NEL. Escapes
        // representing these characters are still allowed in quoted scalars.
        if (text.chars().anyMatch(c -> c >= 0x7f && c <= 0x9f && c != 0x85)) {
            throw new YamlEngineException("Control characters: special characters are not allowed");
        }
        var parser = new BlueprintParser(prepareLegacySyntax(text));
        // Delay merging until construction: Engine's composer merges on raw node text,
        // whereas legacy merge keys are compared after scalar construction.
        var composer = new Composer(SETTINGS, parser) {
            @Override
            protected void composeMappingChildren(List<NodeTuple> children, MappingNode parent) {
                super.composeMappingChildren(children, parent);
                parent.setHasMergeTag(false);
            }
        };
        return new LegacyConstructor().constructSingleDocument(composer.getSingleNode());
    }

    private static Tag resolve(String value, Boolean implicit) {
        if (!implicit) return Tag.STR;
        if (BOOLEAN.matcher(value).matches()) return Tag.BOOL;
        if (INTEGER.matcher(value).matches()) return Tag.INT;
        if (FLOAT.matcher(value).matches()) return Tag.FLOAT;
        if ("<<".equals(value)) return Tag.MERGE;
        if (NULL.matcher(value).matches()) return Tag.NULL;
        if (IMPLICIT_TIMESTAMP.matcher(value).matches()) return TIMESTAMP;
        return Tag.STR;
    }

    private static final Pattern LEGACY_ESCAPE = Pattern.compile("\\\\([\\\\LP/\t])");

    private static String normalizeBreaks(String text) {
        return text.replaceAll("\\r(?=[\\u0085\\u2028\\u2029])", "\n")
            .replace('\u0085', '\n').replace('\u2028', '\n').replace('\u2029', '\n');
    }

    private static String prepareLegacySyntax(String text) {
        if (text.chars().noneMatch(c -> c == '\t' || c == '?' || c == '\\')) return text;
        text = separateFlowKeyIndicators(text);
        var scanner = legacyProbe(text);
        var prepared = new StringBuilder(text.length());
        int flowDepth = 0;
        int previousIndex = 0;
        int previousEnd = 0;
        boolean afterPlain = false;
        while (scanner.hasNext()) {
            Token token = scanner.next();
            int startIndex = token.getStartMark().orElseThrow().getIndex();
            int endIndex = token.getEndMark().orElseThrow().getIndex();
            // Implicit keys and block delimiters have no source text.
            if (startIndex == endIndex && token.getTokenId() != Token.ID.StreamEnd) continue;
            int start = text.offsetByCodePoints(previousEnd, startIndex - previousIndex);
            int end = text.offsetByCodePoints(start, endIndex - startIndex);
            checkTokenGap(text, previousEnd, start, flowDepth > 0, afterPlain);
            prepared.append(text, previousEnd, start);
            String replacement = null;
            afterPlain = false;
            if (token instanceof ScalarToken scalar) {
                afterPlain = scalar.isPlain();
                if (afterPlain && flowDepth > 0 && scalar.getValue().contains("?")) {
                    throw new YamlEngineException("Question mark in a plain flow scalar must be quoted");
                }
                switch (scalar.getStyle()) {
                    case DOUBLE_QUOTED -> replacement = expandLegacyEscapes(text.substring(start, end));
                    case LITERAL, FOLDED -> checkHeaderTabs(text, start, "Tab in a YAML block scalar header");
                    default -> { }
                }
            } else if (token instanceof DirectiveToken<?> directive) {
                if (directive.getValue().isPresent()) {
                    checkHeaderTabs(text, start, "Tab in a YAML directive");
                } else if (end < text.length() && text.charAt(end) == '\t') {
                    throw new YamlEngineException("Tab in a YAML directive");
                }
                // The rest of an unknown directive is ignored, not token separation.
                while (end < text.length() && !isLineBreak(text.charAt(end))) {
                    end += Character.charCount(text.codePointAt(end));
                    endIndex++;
                }
            } else if (token.getTokenId() == Token.ID.Tag && end < text.length() && text.charAt(end) == '\t') {
                throw new YamlEngineException("Tab cannot immediately follow a YAML tag");
            }
            if (replacement == null) prepared.append(text, start, end);
            else prepared.append(replacement);
            flowDepth = nextFlowDepth(flowDepth, token);
            previousIndex = endIndex;
            previousEnd = end;
        }
        return prepared.toString();
    }

    private static void checkTokenGap(String text, int start, int end, boolean inFlow, boolean afterPlain) {
        // Classic consumes trailing blanks on the same line as part of scanning
        // a plain scalar. Otherwise it skips spaces, then (in flow only) tabs.
        boolean seenTab = false;
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (c == '#') {
                while (i + 1 < end && !isLineBreak(text.charAt(i + 1))) i++;
            } else if (isLineBreak(c)) {
                seenTab = false;
                afterPlain = false;
            } else if (c == '\t') {
                if (!inFlow && !afterPlain) throw new YamlEngineException("Tab cannot separate YAML tokens");
                seenTab = true;
            } else if (c == ' ' && seenTab && !afterPlain) {
                throw new YamlEngineException("Tab cannot separate YAML tokens");
            }
        }
    }

    private static void checkHeaderTabs(String text, int start, String message) {
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '#' || isLineBreak(c)) break;
            if (c == '\t') throw new YamlEngineException(message);
        }
    }

    private static boolean isLineBreak(char c) {
        return c == '\n' || c == '\r' || c == '\u0085' || c == '\u2028' || c == '\u2029';
    }

    private static String separateFlowKeyIndicators(String text) {
        if (text.indexOf('?') < 0) return text;
        // Classic recognizes an initial '?' in flow as a key indicator even
        // without following whitespace, e.g. {?column: name}. Let Engine
        // parse that same token boundary; do not touch quoted or block text.
        var scanner = legacyProbe(text);
        var separated = new StringBuilder(text.length());
        int flowDepth = 0;
        int lastIndex = 0;
        int lastOffset = 0;
        while (scanner.hasNext()) {
            Token token = scanner.next();
            flowDepth = nextFlowDepth(flowDepth, token);
            if (flowDepth > 0 && token instanceof ScalarToken scalar
                    && scalar.isPlain() && scalar.getValue().startsWith("?")) {
                int index = scalar.getStartMark().orElseThrow().getIndex() + 1;
                int offset = text.offsetByCodePoints(lastOffset, index - lastIndex);
                separated.append(text, lastOffset, offset).append(' ');
                lastIndex = index;
                lastOffset = offset;
            }
        }
        return lastIndex == 0 ? text : separated.append(text, lastOffset, text.length()).toString();
    }

    private static int nextFlowDepth(int depth, Token token) {
        return switch (token.getTokenId()) {
            case FlowMappingStart, FlowSequenceStart -> depth + 1;
            case FlowMappingEnd, FlowSequenceEnd -> depth - 1;
            default -> depth;
        };
    }

    private static ScannerImpl legacyProbe(String text) {
        // A supported escape of the same width lets Engine locate quoted tokens
        // before the legacy escapes in those tokens are validated and expanded.
        String probe = LEGACY_ESCAPE.matcher(normalizeBreaks(text)).replaceAll(match ->
            java.util.regex.Matcher.quoteReplacement(switch (match.group(1)) {
                case "L", "P", "/" -> "\\N";
                default -> match.group();
            }));
        return new ScannerImpl(SETTINGS, new StreamReader(SETTINGS, probe));
    }

    private static String expandLegacyEscapes(String quoted) {
        return LEGACY_ESCAPE.matcher(quoted).replaceAll(match ->
            java.util.regex.Matcher.quoteReplacement(switch (match.group(1)) {
                case "L" -> "\\u2028";
                case "P" -> "\\u2029";
                case "/" -> throw new YamlEngineException("Unsupported YAML escape: \\/");
                case "\t" -> throw new YamlEngineException("Unsupported YAML escape: backslash followed by a tab");
                default -> match.group();
            }));
    }

    private static final class BlueprintParser extends ParserImpl {
        private final BitSet legacySeparators;
        private int depth;

        BlueprintParser(String text) {
            super(SETTINGS, new StreamReader(SETTINGS, normalizeBreaks(text)));
            legacySeparators = new BitSet();
            int index = 0;
            for (int offset = 0; offset < text.length(); index++) {
                int character = text.codePointAt(offset);
                if (character == 0x2028 || character == 0x2029) legacySeparators.set(index);
                offset += Character.charCount(character);
            }
        }

        @Override
        public Event next() {
            Event event = super.next();
            if (event instanceof NodeEvent node) {
                node.getAnchor().ifPresent(anchor -> {
                    if (anchor.getValue().contains(":")) {
                        throw new YamlEngineException("A legacy YAML anchor or alias cannot contain ':'");
                    }
                });
            }
            switch (event.getEventId()) {
                case MappingStart, SequenceStart -> {
                    checkDepth();
                    depth++;
                    ((CollectionStartEvent) event).getTag().ifPresent(BlueprintParser::checkTag);
                }
                case MappingEnd, SequenceEnd -> depth--;
                case Scalar -> {
                    checkDepth();
                    var scalar = (ScalarEvent) event;
                    scalar.getTag().ifPresent(BlueprintParser::checkTag);
                    if (scalar.getTag().filter("!"::equals).isPresent()) {
                        // Classic resolves the non-specific ! tag as if the value were plain.
                        event = new ScalarEvent(scalar.getAnchor(), java.util.Optional.empty(),
                            new ImplicitTuple(true, false), scalar.getValue(), scalar.getScalarStyle(),
                            scalar.getStartMark(), scalar.getEndMark());
                    }
                    if (!legacySeparators.isEmpty()) {
                        int next = legacySeparators.nextSetBit(event.getStartMark().orElseThrow().getIndex());
                        if (next >= 0 && next < event.getEndMark().orElseThrow().getIndex()) {
                            throw new YamlEngineException("Legacy Unicode line or paragraph separator inside a scalar; use an explicit \\L or \\P escape");
                        }
                    }
                }
                default -> { }
            }
            return event;
        }

        private void checkDepth() {
            // The original composer counted ancestor nodes, not the current node.
            if (depth > MAX_DEPTH) throw new YamlEngineException("Nesting Depth exceeded max " + MAX_DEPTH);
        }

        private static void checkTag(String tag) {
            if (tag.startsWith(TAG_PREFIX) && !STANDARD_TAGS.contains(new Tag(tag))) {
                throw new YamlEngineException("Global tag is not allowed: " + tag);
            }
        }
    }

    private static final class LegacyConstructor extends StandardConstructor {
        LegacyConstructor() {
            super(SETTINGS);
            tagConstructors.keySet().retainAll(STANDARD_TAGS);
            tagConstructors.put(Tag.NULL, node -> { scalar(node); return null; });
            tagConstructors.put(Tag.BOOL, node -> BOOLEANS.get(scalar(node).toLowerCase(Locale.ROOT)));
            tagConstructors.put(Tag.INT, node -> integer(scalar(node)));
            tagConstructors.put(Tag.FLOAT, node -> floatingPoint(scalar(node)));
            tagConstructors.put(TIMESTAMP, node -> timestamp(scalar(node)));
            tagConstructors.put(BINARY, node -> Base64.getDecoder().decode(scalar(node).replaceAll("\\s", "")));
            tagConstructors.put(OMAP, node -> {
                Map<Object, Object> entries = new LinkedHashMap<>();
                for (Node element : ((SequenceNode) node).getValue()) {
                    NodeTuple entry = singleEntry(element, "!!omap");
                    entries.put(constructObject(entry.getKeyNode()), constructObject(entry.getValueNode()));
                }
                return entries;
            });
            tagConstructors.put(PAIRS, node -> {
                List<Object[]> pairs = new ArrayList<>();
                for (Node element : ((SequenceNode) node).getValue()) {
                    NodeTuple pair = singleEntry(element, "!!pairs");
                    pairs.add(new Object[] {constructObject(pair.getKeyNode()), constructObject(pair.getValueNode())});
                }
                return pairs;
            });
        }

        private static NodeTuple singleEntry(Node element, String tag) {
            if (!(element instanceof MappingNode map) || map.getValue().size() != 1) {
                throw new YamlEngineException("Expected a single mapping entry in " + tag);
            }
            return map.getValue().getFirst();
        }

        @Override
        protected void flattenMapping(MappingNode node) {
            var keys = new HashSet<>();
            for (NodeTuple entry : node.getValue()) {
                if (!isMerge(entry)) {
                    Node keyNode = entry.getKeyNode();
                    Object key = constructObject(keyNode);
                    if (!keys.add(key)) {
                        throw new DuplicateKeyException(node.getStartMark(), key, keyNode.getStartMark());
                    }
                }
            }
            if (node.getValue().stream().anyMatch(LegacyConstructor::isMerge)) {
                Map<Object, NodeTuple> entries = new LinkedHashMap<>();
                merge(node, entries, true);
                node.setValue(new ArrayList<>(entries.values()));
            }
        }

        private static boolean isMerge(NodeTuple entry) {
            return Tag.MERGE.equals(entry.getKeyNode().getTag());
        }

        private void merge(MappingNode node, Map<Object, NodeTuple> entries, boolean explicit) {
            for (NodeTuple entry : node.getValue()) {
                if (isMerge(entry)) {
                    Node source = entry.getValueNode();
                    if (source instanceof SequenceNode sequence) {
                        for (Node element : sequence.getValue()) mergeSource(element, entries);
                    } else {
                        mergeSource(source, entries);
                    }
                } else {
                    Object key = constructObject(entry.getKeyNode());
                    if (explicit) entries.put(key, entry);
                    else entries.putIfAbsent(key, entry);
                }
            }
        }

        private void mergeSource(Node source, Map<Object, NodeTuple> entries) {
            if (!(source instanceof MappingNode map)) throw new YamlEngineException("Expected a mapping to merge");
            merge(map, entries, false);
        }
    }

    private static String scalar(Node node) {
        return ((ScalarNode) node).getValue();
    }

    private static Number integer(String scalar) {
        String value = scalar.replace("_", "");
        int sign = value.startsWith("-") ? -1 : 1;
        if (value.startsWith("-") || value.startsWith("+")) value = value.substring(1);
        if (value.indexOf(':') >= 0 && !value.startsWith("0")) {
            // Legacy sexagesimal integer arithmetic was performed in 32 bits.
            int total = 0;
            int base = 1;
            String[] digits = value.split(":");
            for (int i = digits.length - 1; i >= 0; i--) {
                total += Long.parseLong(digits[i]) * base;
                base *= 60;
            }
            return Integer.valueOf(sign * total);
        }
        int radix = 10;
        if (value.startsWith("0b")) { radix = 2; value = value.substring(2); }
        else if (value.startsWith("0x")) { radix = 16; value = value.substring(2); }
        else if (value.length() > 1 && value.startsWith("0")) { radix = 8; value = value.substring(1); }
        String signed = sign < 0 ? "-" + value : value;
        try {
            return Integer.valueOf(signed, radix);
        } catch (NumberFormatException notInt) {
            try {
                return Long.valueOf(signed, radix);
            } catch (NumberFormatException notLong) {
                return new BigInteger(signed, radix);
            }
        }
    }

    private static double floatingPoint(String scalar) {
        String value = scalar.replace("_", "");
        int sign = value.startsWith("-") ? -1 : 1;
        if (value.startsWith("-") || value.startsWith("+")) value = value.substring(1);
        if (value.equalsIgnoreCase(".inf")) return sign * Double.POSITIVE_INFINITY;
        if (value.equalsIgnoreCase(".nan")) return Double.NaN;
        if (value.indexOf(':') < 0) return sign * Double.parseDouble(value);
        double total = 0;
        int base = 1;
        String[] digits = value.split(":");
        for (int i = digits.length - 1; i >= 0; i--) {
            total += Double.parseDouble(digits[i]) * base;
            base *= 60;
        }
        return sign * total;
    }

    private static Date timestamp(String value) {
        var match = EXPLICIT_TIMESTAMP.matcher(value);
        if (!match.matches()) throw new YamlEngineException("Invalid YAML timestamp: " + value);
        String zone = match.group(8) == null ? "UTC" : "GMT" + match.group(8)
            + (match.group(9) == null ? "00" : ":" + match.group(9));
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone(zone));
        calendar.clear();
        calendar.set(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)) - 1, Integer.parseInt(match.group(3)));
        if (match.group(4) != null) {
            double seconds = Double.parseDouble(match.group(6) + (match.group(7) == null ? "" : "." + match.group(7)));
            int whole = (int) Math.floor(seconds);
            calendar.set(Calendar.HOUR_OF_DAY, Integer.parseInt(match.group(4)));
            calendar.set(Calendar.MINUTE, Integer.parseInt(match.group(5)));
            calendar.set(Calendar.SECOND, whole);
            calendar.set(Calendar.MILLISECOND, (int) Math.round((seconds - whole) * 1000));
        }
        return calendar.getTime();
    }
}
