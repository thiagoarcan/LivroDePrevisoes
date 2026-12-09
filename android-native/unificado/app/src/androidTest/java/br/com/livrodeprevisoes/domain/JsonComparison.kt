package br.com.livrodeprevisoes.domain

import org.json.JSONArray
import org.json.JSONObject

private fun structure(value: Any?): Any? = when(value) {
    is JSONObject -> value.keys().asSequence().associateWith { structure(value.get(it)) }
    is JSONArray -> (0 until value.length()).map { structure(value.get(it)) }
    is Number -> value.toString().toBigDecimal().stripTrailingZeros()
    else -> value
}

internal fun JSONObject.similar(other: JSONObject) = structure(this) == structure(other)
