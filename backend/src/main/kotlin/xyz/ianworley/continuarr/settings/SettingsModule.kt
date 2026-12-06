package xyz.ianworley.continuarr.settings

import org.springframework.modulith.ApplicationModule
import org.springframework.modulith.PackageInfo

// Any module may read settings through AppSettings and AppSettingKeys. The table stays behind settings.store.
@PackageInfo
@ApplicationModule(allowedDependencies = [])
private class SettingsModule
