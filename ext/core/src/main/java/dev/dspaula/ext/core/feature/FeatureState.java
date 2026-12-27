package dev.dspaula.ext.core.feature;

/**
 * Represents the lifecycle state of an extension feature.
 */
public enum FeatureState {
    DISABLED,
    ENABLED,
    STARTING,
    RUNNING,
    STOPPING,
    ERROR
}
