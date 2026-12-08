package xyz.ianworley.continuarr.settings

object AppSettingKeys {
	const val PLEX_TV_BASE_URL = "continuarr.plex-tv.base-url"

	// The X-Plex-* headers plex.tv identifies Continuarr by. Never change the client ID once seeded: plex.tv would see a new device.
	const val PLEX_CLIENT_ID = "continuarr.plex-tv.client-id"
	const val PLEX_PRODUCT = "continuarr.plex-tv.product"
	const val PLEX_VERSION = "continuarr.plex-tv.version"
	const val PLEX_PLATFORM = "continuarr.plex-tv.platform"
	const val PLEX_DEVICE = "continuarr.plex-tv.device"
	const val PLEX_DEVICE_NAME = "continuarr.plex-tv.device-name"
}
