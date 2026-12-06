package xyz.ianworley.continuarr.settings

import org.springframework.stereotype.Service
import xyz.ianworley.continuarr.settings.store.AppSettingRepository

/** Reads the database on every call, so an UPDATE to a row takes effect without a restart. */
@Service
class AppSettings(private val repository: AppSettingRepository) {

	/** Throws IllegalStateException naming the key when its row is missing or [AppSettingKey.parse] rejects the value. */
	fun <T> get(key: AppSettingKey<T>): T {
		val row = checkNotNull(repository.findByConfigKey(key.name)) { "No app_settings row for ${key.name}" }
		return runCatching { key.parse(row.configValue) }
			.getOrElse { throw IllegalStateException("The app_settings value for ${key.name} doesn't parse", it) }
	}
}
