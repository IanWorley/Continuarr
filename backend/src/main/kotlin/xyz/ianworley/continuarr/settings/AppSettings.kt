package xyz.ianworley.continuarr.settings

import org.springframework.boot.convert.ApplicationConversionService
import org.springframework.stereotype.Service
import xyz.ianworley.continuarr.settings.store.AppSettingRepository

/** Reads the database on every call, so an UPDATE to a row takes effect without a restart. */
@Service
class AppSettings(private val repository: AppSettingRepository) {

	private val conversion = ApplicationConversionService.getSharedInstance()

	/**
	 * Converts the stored string for [key], a constant in [AppSettingKeys], to [T]. Throws IllegalStateException
	 * naming the key when its row is missing or its value doesn't convert.
	 */
	final inline fun <reified T : Any> get(key: String): T = get(key, T::class.javaObjectType)

	@PublishedApi
	internal fun <T : Any> get(key: String, type: Class<T>): T {
		val row = checkNotNull(repository.findByConfigKey(key)) { "No app_settings row for $key" }
		val value = runCatching { conversion.convert(row.configValue, type) }
			.getOrElse { throw IllegalStateException("The app_settings value for $key doesn't convert", it) }
		return checkNotNull(value) { "The app_settings value for $key is empty" }
	}
}
