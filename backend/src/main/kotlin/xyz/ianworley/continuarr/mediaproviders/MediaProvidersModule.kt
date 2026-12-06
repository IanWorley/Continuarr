package xyz.ianworley.continuarr.mediaproviders

import org.springframework.modulith.ApplicationModule
import org.springframework.modulith.PackageInfo

// Other modules see only this package: MediaServer and the shared model. Inside, calls flow
// controller → service → provider → this package. settings supplies the plex.tv base URL and client identity.
@PackageInfo
@ApplicationModule(allowedDependencies = ["settings"])
private class MediaProvidersModule
