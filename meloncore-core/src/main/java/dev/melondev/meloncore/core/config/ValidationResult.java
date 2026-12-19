package dev.melondev.meloncore.core.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Structured outcome of validating a candidate YAML configuration prior to hot-reload activation.
 */
public final class ValidationResult {

    private final List<String> errors = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    public static ValidationResult ok() {
        return new ValidationResult();
    }

    public ValidationResult error(String message) {
        errors.add(Objects.requireNonNull(message, "message"));
        return this;
    }

    public ValidationResult warn(String message) {
        warnings.add(Objects.requireNonNull(message, "message"));
        return this;
    }

    public ValidationResult merge(String scope, ValidationResult other) {
        if (other == null) {
            return this;
        }
        for (String e : other.errors) {
            errors.add("[" + scope + "] " + e);
        }
        for (String w : other.warnings) {
            warnings.add("[" + scope + "] " + w);
        }
        return this;
    }

    public boolean isValid() {
        return errors.isEmpty();
    }

    public List<String> errors() {
        return Collections.unmodifiableList(errors);
    }

    public List<String> warnings() {
        return Collections.unmodifiableList(warnings);
    }
}
