package ru.spliterash.core.example

/** Kotlin data class stored in a JSON column; `currency` has a default, so old rows without it still load. */
/** `map`, `path`, `v` and `raw` are names the generated decoder once used for its own locals: a field with such a name must still decode. */
data class WalletSettings(val title: String, val currency: String = "RUB", val map: String? = null, val path: String? = null, val v: String? = null, val raw: String? = null)
