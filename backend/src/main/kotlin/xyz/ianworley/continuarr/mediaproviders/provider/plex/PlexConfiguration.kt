package xyz.ianworley.continuarr.mediaproviders.provider.plex

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import xyz.ianworley.continuarr.settings.AppSettings

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PlexSeedProperties::class)
class PlexConfiguration {

	@Bean
	fun plexConnectionStore(repository: PlexConnectionRepository): PlexConnectionStore = PlexConnectionStore(repository)

	@Bean
	fun plexEnvironmentSeed(properties: PlexSeedProperties, store: PlexConnectionStore): PlexEnvironmentSeed =
		PlexEnvironmentSeed(properties, store)

	// The key is created at bean init, after Liquibase and before the server takes requests, so no request runs without one.
	@Bean
	fun plexDeviceKeyStore(repository: PlexDeviceKeyRepository): PlexDeviceKeyStore = PlexDeviceKeyStore(repository)

	@Bean
	fun plexTvClient(appSettings: AppSettings): PlexTvClient = PlexTvClient(appSettings)

	@Bean
	fun plexDeviceAuth(client: PlexTvClient, keys: PlexDeviceKeyStore, appSettings: AppSettings): PlexDeviceAuth =
		PlexDeviceAuth(client, keys, appSettings)
}
