package xyz.ianworley.continuarr.settings

import java.net.URI

object AppSettingKeys {
	val PLEX_TV_BASE_URL = appSettingKey<URI>("continuarr.plex-tv.base-url")
}
