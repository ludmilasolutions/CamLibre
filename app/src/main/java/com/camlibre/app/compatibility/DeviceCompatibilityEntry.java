package com.camlibre.app.compatibility;

import com.camlibre.app.engine.CameraProtocol;

import java.util.Collections;
import java.util.List;

/**
 * Structured compatibility metadata for a camera manufacturer or platform family.
 */
public final class DeviceCompatibilityEntry {
    public final String id;
    public final String vendorOrPlatform;
    public final String knownModels;
    public final List<CameraProtocol> documentedProtocols;
    public final String capabilitiesSummary;
    public final String setupRequirements;
    public final String cloudDependency;
    public final String limitations;
    public final String technicalSource;
    public final String implementationStatus;
    public final String testStatus;
    public final boolean physicalVerified;
    public final CompatibilityStatus status;

    public DeviceCompatibilityEntry(
            String id,
            String vendorOrPlatform,
            String knownModels,
            List<CameraProtocol> documentedProtocols,
            String capabilitiesSummary,
            String setupRequirements,
            String cloudDependency,
            String limitations,
            String technicalSource,
            String implementationStatus,
            String testStatus,
            boolean physicalVerified,
            CompatibilityStatus status) {
        this.id = id;
        this.vendorOrPlatform = vendorOrPlatform;
        this.knownModels = knownModels;
        this.documentedProtocols = Collections.unmodifiableList(documentedProtocols);
        this.capabilitiesSummary = capabilitiesSummary;
        this.setupRequirements = setupRequirements;
        this.cloudDependency = cloudDependency;
        this.limitations = limitations;
        this.technicalSource = technicalSource;
        this.implementationStatus = implementationStatus;
        this.testStatus = testStatus;
        this.physicalVerified = physicalVerified;
        this.status = status;
    }
}
