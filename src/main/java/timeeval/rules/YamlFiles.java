package timeeval.rules;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Reads YAML files into Java records. */
public final class YamlFiles {

    /**
     * Jackson with its YAML parser. Unknown fields are errors, so a typo such as "holidy: true" is reported instead
     * of silently ignored.
     */
    private static final ObjectMapper MAPPER = new ObjectMapper(new YAMLFactory())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);

    private YamlFiles() {
    }

    /**
     * Reads a file into a Java record. Jackson maps fields by name: a YAML key "wages" fills the record component
     * {@code wages}.
     */
    public static <T> T read(Path path, Class<T> type) throws IOException {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".yaml") && !name.endsWith(".yml")) {
            throw new IllegalArgumentException("unsupported file type (use .yaml or .yml): " + path);
        }
        return read(Files.readString(path), type);
    }

    /** Reads YAML text into a Java record (used by tests and callers that already have the text). */
    public static <T> T read(String content, Class<T> type) throws IOException {
        return MAPPER.readValue(content, type);
    }
}
