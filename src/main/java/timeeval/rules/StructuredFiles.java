package timeeval.rules;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Reads YAML or JSON files into Java records, choosing the format from the file extension. */
public final class StructuredFiles {

    public enum Format {
        YAML,
        JSON
    }

    private StructuredFiles() {
    }

    public static Format formatOf(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".yaml") || name.endsWith(".yml")) {
            return Format.YAML;
        }
        if (name.endsWith(".json")) {
            return Format.JSON;
        }
        throw new IllegalArgumentException("unsupported file type (use .yaml, .yml or .json): " + path);
    }

    /**
     * Reads a file into a Java record. Jackson maps fields by name: a YAML/JSON key "wages" fills the record
     * component {@code wages}. YAML and JSON produce the same objects, which is why both formats behave identically.
     */
    public static <T> T read(Path path, Class<T> type) throws IOException {
        return read(Files.readString(path), formatOf(path), type);
    }

    public static <T> T read(String content, Format format, Class<T> type) throws IOException {
        return mapper(format).readValue(content, type);
    }

    public static ObjectMapper mapper(Format format) {
        ObjectMapper mapper = format == Format.YAML ? new ObjectMapper(new YAMLFactory()) : new ObjectMapper();
        // Unknown fields are errors, so a typo such as "holidy: true" is reported instead of silently ignored.
        return mapper.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
    }
}
