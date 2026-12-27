package dev.dspaula.ext.core.feature;

import java.util.Objects;

/**
 * Immutable metadata describing an extension feature.
 */
public final class FeatureDescriptor {

    private final String id;
    private final String name;
    private final String description;
    private final String version;

    public FeatureDescriptor(
            String id,
            String name,
            String description,
            String version
    ) {
        this.id = requireText(id, "id");
        this.name = requireText(name, "name");
        this.description = requireText(description, "description");
        this.version = requireText(version, "version");
    }

    private static String requireText(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " must not be null");

        if (value.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    fieldName + " must not be empty"
            );
        }

        return value.trim();
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getVersion() {
        return version;
    }

    @Override
    public boolean equals(Object object) {
        if (this == object) {
            return true;
        }

        if (!(object instanceof FeatureDescriptor)) {
            return false;
        }

        FeatureDescriptor that = (FeatureDescriptor) object;
        return id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "FeatureDescriptor{" +
                "id='" + id + '\'' +
                ", name='" + name + '\'' +
                ", version='" + version + '\'' +
                '}';
    }
}
