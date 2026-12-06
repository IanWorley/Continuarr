package xyz.ianworley.continuarr.settings

/** App-wide settings. Read one with `appSettings.get<URI>(AppSettingKeys.PLEX_TV_BASE_URL)`. */
interface AppSettings {

	/**
	 * Converts the stored string for [key], a constant in [AppSettingKeys], to [type]. Throws IllegalStateException
	 * naming the key when its row is missing or its value doesn't convert.
	 */
	fun <T : Any> get(key: String, type: Class<T>): T
}

inline fun <reified T : Any> AppSettings.get(key: String): T = get(key, T::class.javaObjectType)
