package dev.dspaula.ext.core.feature;

/**
 * Provisional contract exposing the metadata and state of an extension feature.
 * Execution operations will be defined when the runtime registry has a consumer.
 */
public interface ExtFeature {

    FeatureDescriptor getDescriptor();

    FeatureState getState();
}
