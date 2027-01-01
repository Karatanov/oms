@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package oms.components

import kotlin.js.JsAny
import kotlin.js.js

private external interface RegistryCollator : JsAny {
    fun compare(left: String, right: String): Int
}

private fun createRegistryCollator(locale: String): RegistryCollator =
    js("new Intl.Collator(locale, {usage: 'sort', sensitivity: 'accent', numeric: true})")

private val registryCollators = mutableMapOf<String, RegistryCollator>()

internal fun registryTextOrder(locale: String): Comparator<String> {
    val collator = registryCollators.getOrPut(locale) { createRegistryCollator(locale) }
    return Comparator { left, right -> collator.compare(left, right) }
}
