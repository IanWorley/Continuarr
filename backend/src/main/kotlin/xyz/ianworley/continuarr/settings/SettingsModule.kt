package xyz.ianworley.continuarr.settings

import org.springframework.modulith.ApplicationModule
import org.springframework.modulith.PackageInfo

// Other modules see AppSettings and AppSettingKeys. The table stays in settings.store.
@PackageInfo
@ApplicationModule(allowedDependencies = [])
private class SettingsModule
