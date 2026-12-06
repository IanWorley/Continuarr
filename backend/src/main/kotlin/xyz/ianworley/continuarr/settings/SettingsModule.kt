package xyz.ianworley.continuarr.settings

import org.springframework.modulith.ApplicationModule
import org.springframework.modulith.PackageInfo

// Other modules see AppSettings, the keys and their converters, and parseBaseUrlOrNull. The table stays in settings.store.
@PackageInfo
@ApplicationModule(allowedDependencies = [])
private class SettingsModule
