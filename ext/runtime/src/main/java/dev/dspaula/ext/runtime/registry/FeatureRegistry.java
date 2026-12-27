package dev.dspaula.ext.runtime.registry;

import dev.dspaula.ext.core.feature.ExtFeature;
import dev.dspaula.ext.core.feature.FeatureDescriptor;
import dev.dspaula.ext.core.result.OperationError;
import dev.dspaula.ext.core.result.OperationResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Thread-safe registry of extension features.
 *
 * Registration does not start or enable a feature.
 */
public final class FeatureRegistry {

    private final Map<String, ExtFeature> features = new LinkedHashMap<>();

    /**
     * Registers a feature using its descriptor ID as its unique identity.
     *
     * @return success, or a failure if the ID is already registered
     */
    public synchronized OperationResult register(ExtFeature feature) {
        Objects.requireNonNull(feature, "feature must not be null");

        FeatureDescriptor descriptor = Objects.requireNonNull(
                feature.getDescriptor(),
                "feature descriptor must not be null"
        );

        String id = descriptor.getId();

        if (features.containsKey(id)) {
            return OperationResult.failure(new OperationError(
                    "FEATURE_ALREADY_REGISTERED",
                    "A feature with ID '" + id + "' is already registered"
            ));
        }

        features.put(id, feature);
        return OperationResult.success();
    }

    /**
     * Removes a registered feature by ID.
     *
     * @return success, or a failure if the ID is not registered
     */
    public synchronized OperationResult unregister(String id) {
        Objects.requireNonNull(id, "id must not be null");

        if (features.remove(id) == null) {
            return OperationResult.failure(new OperationError(
                    "FEATURE_NOT_REGISTERED",
                    "No feature with ID '" + id + "' is registered"
            ));
        }

        return OperationResult.success();
    }

    /**
     * Returns a registered feature by ID.
     */
    public synchronized Optional<ExtFeature> getFeature(String id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(features.get(id));
    }

    /**
     * Returns an immutable snapshot of registered features.
     */
    public synchronized List<ExtFeature> getFeatures() {
        return Collections.unmodifiableList(
                new ArrayList<>(features.values())
        );
    }

    /**
     * Returns the number of registered features.
     */
    public synchronized int size() {
        return features.size();
    }

    /**
     * Indicates whether the registry contains no features.
     */
    public synchronized boolean isEmpty() {
        return features.isEmpty();
    }
}
