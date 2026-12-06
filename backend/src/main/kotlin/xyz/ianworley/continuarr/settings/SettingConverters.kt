package xyz.ianworley.continuarr.settings

import java.net.URI

fun stringKey(name: String) = AppSettingKey(name, { it }, { it })

fun intKey(name: String) = AppSettingKey(name, String::toInt, Int::toString)

// toBooleanStrict throws on a typo, where toBoolean would read it as false.
fun booleanKey(name: String) = AppSettingKey(name, String::toBooleanStrict, Boolean::toString)

fun baseUrlKey(name: String) = AppSettingKey(name, ::parseBaseUrl, URI::toString)
