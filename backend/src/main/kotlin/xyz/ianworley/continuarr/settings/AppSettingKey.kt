package xyz.ianworley.continuarr.settings

/** A key in app_settings. [AppSettings.get] converts the stored string to [type]. */
class AppSettingKey<T : Any>(val name: String, val type: Class<T>)

inline fun <reified T : Any> appSettingKey(name: String) = AppSettingKey(name, T::class.javaObjectType)
