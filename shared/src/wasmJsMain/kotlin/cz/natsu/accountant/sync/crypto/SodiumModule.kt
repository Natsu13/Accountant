@file:JsModule("libsodium-wrappers-sumo")

package cz.natsu.accountant.sync.crypto

/** Modul libsodium.js (CommonJS, proto přes výchozí export). */
@JsName("default")
internal external val sodiumModule: JsAny
