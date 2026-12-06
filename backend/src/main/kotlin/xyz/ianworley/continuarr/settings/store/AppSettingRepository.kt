package xyz.ianworley.continuarr.settings.store

import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.UpdateTimestamp
import org.springframework.data.repository.Repository
import java.time.Instant

// See 0006-app-settings.sql.
@Entity
@Table(name = "app_settings")
class AppSettingRow(
	val configKey: String,
	val configValue: String,
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	val id: Long? = null,
	@UpdateTimestamp val updatedAt: Instant? = null,
)

interface AppSettingRepository : Repository<AppSettingRow, Long> {

	fun findByConfigKey(configKey: String): AppSettingRow?

	fun save(row: AppSettingRow): AppSettingRow
}
