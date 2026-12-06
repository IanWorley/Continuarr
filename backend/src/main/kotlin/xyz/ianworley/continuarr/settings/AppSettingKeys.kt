package xyz.ianworley.continuarr.settings

// The only main-source file that holds a key's name. A migration that seeds a key adds its constant here.
object AppSettingKeys {
	val PLEX_TV_BASE_URL = baseUrlKey("continuarr.plex-tv.base-url")
}
