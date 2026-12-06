package xyz.ianworley.continuarr.settings

/** A key in app_settings. [parse] throws on a value it rejects. */
class AppSettingKey<T>(val name: String, val parse: (String) -> T, val format: (T) -> String)
