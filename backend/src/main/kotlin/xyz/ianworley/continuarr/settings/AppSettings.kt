package xyz.ianworley.continuarr.settings

import org.springframework.boot.convert.ApplicationConversionService
import org.springframework.stereotype.Service
import xyz.ianworley.continuarr.settings.store.AppSettingRepository

/** Reads the database on every call, so an UPDATE to a row takes effect without a restart. */
@Service
class AppSettings(private val repository: AppSettingRepository) {

	private val conversion = ApplicationConversionService.getSharedInstance()

	/** Throws IllegalStateException naming the key when its row is missing or its value doesn't convert to the key's type. */
	fun <T : Any> get(key: AppSettingKey<T>): T {
		val row = checkNotNull(repository.findByConfigKey(key.name)) { "No app_settings row for ${key.name}" }
		val value = runCatching { conversion.convert(row.configValue, key.type) }
			.getOrElse { throw IllegalStateException("The app_settings value for ${key.name} doesn't convert", it) }
		return checkNotNull(value) { "The app_settings value for ${key.name} is empty" }
	}
}
