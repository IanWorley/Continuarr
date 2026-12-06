package xyz.ianworley.continuarr.settings.store

import org.springframework.boot.convert.ApplicationConversionService
import org.springframework.stereotype.Service
import xyz.ianworley.continuarr.settings.AppSettings

/** Reads the database on every call, so an UPDATE to a row takes effect without a restart. */
@Service
class DatabaseAppSettings(private val repository: AppSettingRepository) : AppSettings {

	private val conversion = ApplicationConversionService.getSharedInstance()

	override fun <T : Any> get(key: String, type: Class<T>): T {
		val row = checkNotNull(repository.findByConfigKey(key)) { "No app_settings row for $key" }
		val value = runCatching { conversion.convert(row.configValue, type) }
			.getOrElse { throw IllegalStateException("The app_settings value for $key doesn't convert", it) }
		return checkNotNull(value) { "The app_settings value for $key is empty" }
	}
}
