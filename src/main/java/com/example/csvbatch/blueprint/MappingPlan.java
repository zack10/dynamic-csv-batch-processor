package com.example.csvbatch.blueprint;

import com.example.csvbatch.AppProperties;
import com.example.csvbatch.normalization.Command;

import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Immutable plan: header resolution and operation selection happen only once.
 */
public final class MappingPlan {
    private record Evaluated(List<String> values, long dropEmptyRemoved, long distinctRemoved) { }

    private record Compiled(String name, Function<String[], Evaluated> old,
                            Function<String[], List<String>> next, Function<String[], List<String>> property,
                            boolean distinct) {
    }

    private final List<Compiled> mappings;
    private final AppProperties limits;

    public MappingPlan(Blueprint blueprint, String[] header, AppProperties limits) {
        this.limits = limits;
        Map<String, Integer> names = new HashMap<>();
        if (header != null) {
            for (int i = 0; i < header.length; i++) {
                if (header[i].isBlank() || names.put(header[i], i) != null) {
                    throw new IllegalArgumentException("Empty or duplicate header: " + header[i]);
                }
            }
        }
        mappings = blueprint.mappings().stream().map(m -> new Compiled(m.name(),
                compileDetailed(m.oldIdValues(), names), compile(m.newIdValue(), names), compile(m.metadataToUpdate(), names),
                Boolean.TRUE.equals(m.oldIdValues().distinct()))).toList();
    }

    public List<Command> apply(String[] row, long record) {
        var result = new ArrayList<Command>(mappings.size());
        for (int i = 0; i < mappings.size(); i++) {
            var m = mappings.get(i);
            try {
                var evaluated = m.old().apply(row);
                var old = evaluated.values();
                String next = m.next().apply(row).getFirst();
                String key = m.property().apply(row).getFirst();
                validate(old, next, key, limits);
                if (!m.distinct()) {
                    var distinct = new HashSet<String>();
                    for (String id : old) {
                        if (!distinct.add(id)) throw new IllegalArgumentException("Duplicate old ID: " + id);
                    }
                }
                result.add(new Command(record, i, m.name(), old, next, key,
                        evaluated.dropEmptyRemoved(), evaluated.distinctRemoved()));
            } catch (RuntimeException ex) {
                throw new IllegalArgumentException("Source record " + record + ", mapping " + m.name() + ": " + ex.getMessage(), ex);
            }
        }
        return result;
    }

    public static void validate(List<String> old, String next, String key, AppProperties limits) {
        int max = limits.property(key).maxLength();
        if (old == null || old.isEmpty() || old.size() > limits.maxOldIds()) {
            throw new IllegalArgumentException("Old values must contain 1.." + limits.maxOldIds() + " IDs");
        }
        validateId(next, max);
        old.forEach(id -> validateId(id, max));
    }

    private static void validateId(String id, int max) {
        if (id == null || id.isBlank() || id.length() > max || id.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("ID is blank, contains NUL, or exceeds property max-length " + max);
        }
    }

    static String resolveConstantProperty(Blueprint.Value property) {
        // Use the same transforms and valueMap lookup as command generation.
        return compile(property, Map.of()).apply(new String[0]).getFirst();
    }

    private static Function<String[], List<String>> compile(Blueprint.Value value, Map<String, Integer> header) {
        Function<String[], Evaluated> compiled = compileDetailed(value, header);
        return row -> compiled.apply(row).values();
    }

    private static Function<String[], Evaluated> compileDetailed(Blueprint.Value value, Map<String, Integer> header) {
        var source = value.source();
        List<Integer> indexes;
        if (source.column() != null) indexes = List.of(resolve(source.column(), header));
        else if (source.columns() != null) indexes = source.columns().stream().map(s -> resolve(s, header)).toList();
        else if (source.index() != null) indexes = List.of(source.index());
        else if (source.indexes() != null) indexes = source.indexes();
        else indexes = List.of();
        var transforms = value.transforms() == null ? List.<String>of() : value.transforms();
        Pattern split = value.split() == null ? null : Pattern.compile(Pattern.quote(value.split().delimiter()));
        return row -> {
            var values = new ArrayList<String>();
            if (source.constant() != null) values.add(source.constant());
            else for (int index : indexes) {
                if (index >= row.length) throw new IllegalArgumentException("Missing column index " + index);
                values.add(row[index]);
            }
            if (Boolean.TRUE.equals(source.trim())) {
                for (int i = 0; i < values.size(); i++) {
                    String original = values.get(i);
                    String trimmed = Blueprint.trimSourceValue(original);
                    if (!original.isEmpty() && trimmed.isEmpty()) throw new IllegalArgumentException("Source value is empty after trimming");
                    values.set(i, trimmed);
                }
            }
            if (split != null) values = new ArrayList<>(Arrays.asList(split.split(values.getFirst(), -1)));
            for (String transform : transforms) values.replaceAll(s -> transform(s, transform));
            long dropEmptyRemoved = 0;
            if (Boolean.TRUE.equals(value.dropEmpty())) {
                dropEmptyRemoved = values.stream().filter(String::isEmpty).count();
                values.removeIf(String::isEmpty);
            }
            long distinctRemoved = 0;
            if (Boolean.TRUE.equals(value.distinct())) {
                var distinct = new LinkedHashSet<>(values);
                distinctRemoved = values.size() - distinct.size();
                values = new ArrayList<>(distinct);
            }
            if (value.valueMap() != null) values.replaceAll(s -> {
                String mapped = value.valueMap().get(s);
                if (mapped == null) throw new IllegalArgumentException("Unmapped property value: " + s);
                return mapped;
            });
            return new Evaluated(values, dropEmptyRemoved, distinctRemoved);
        };
    }

    static String transform(String value, String transformation) {
        return switch (transformation) {
            case "trim" -> value.strip();
            case "uppercase" -> value.toUpperCase(Locale.ROOT);
            case "lowercase" -> value.toLowerCase(Locale.ROOT);
            case "strip-leading-zeros" -> stripLeadingZeros(value);
            default -> {
                if (transformation.startsWith("strip-prefix:")) {
                    yield stripPrefix(value, transformation.substring("strip-prefix:".length()));
                }
                if (transformation.startsWith("strip-suffix:")) {
                    yield stripSuffix(value, transformation.substring("strip-suffix:".length()));
                }
                throw new IllegalStateException("Uncompiled transformation");
            }
        };
    }

    private static String stripPrefix(String value, String prefix) {
        return value.startsWith(prefix) ? value.substring(prefix.length()) : value;
    }

    private static String stripSuffix(String value, String suffix) {
        return !suffix.isEmpty() && value.endsWith(suffix)
            ? value.substring(0, value.length() - suffix.length()) : value;
    }

    static String stripLeadingZeros(String value) {
        if (!value.matches("[0-9]+")) return value;
        int firstNonZero = 0;
        while (firstNonZero < value.length() - 1 && value.charAt(firstNonZero) == '0') {
            firstNonZero++;
        }
        return value.substring(firstNonZero);
    }

    private static int resolve(String name, Map<String, Integer> header) {
        Integer index = header.get(name);
        if (index == null) {
            throw new IllegalArgumentException("Missing header: " + name);
        }
        return index;
    }
}
