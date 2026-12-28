package com.deadshot.ai.core.mcp

import org.json.JSONArray
import org.json.JSONObject

/** Bounded validator for the JSON Schema keywords commonly used by MCP tool inputs. */
object McpToolInputSchemaValidator {
    fun validate(schema: JSONObject, input: JSONObject) {
        require(schema.optString("type", "object") == "object") {
            "MCP tool input schema must describe a JSON object."
        }
        validateObject(schema, input, "$", 0)
    }

    private fun validateObject(schema: JSONObject, value: JSONObject, path: String, depth: Int) {
        require(depth <= MAX_SCHEMA_DEPTH) { "MCP input schema nesting exceeds the supported depth." }
        val required = schema.optJSONArray("required") ?: JSONArray()
        for (index in 0 until required.length()) {
            val name = required.optString(index)
            require(value.has(name) && !value.isNull(name)) { "MCP input is missing required property '$path$name'." }
        }
        val properties = schema.optJSONObject("properties") ?: JSONObject()
        val allowAdditional = schema.optBoolean("additionalProperties", true)
        val keys = value.keys().asSequence().toList()
        for (key in keys) {
            val propertySchema = properties.optJSONObject(key)
            if (propertySchema == null) {
                require(allowAdditional) { "MCP input contains undeclared property '$path$key'." }
                continue
            }
            validateValue(propertySchema, value.opt(key), "$path$key", depth + 1)
        }
    }

    private fun validateValue(schema: JSONObject, value: Any?, path: String, depth: Int) {
        require(depth <= MAX_SCHEMA_DEPTH) { "MCP input schema nesting exceeds the supported depth." }
        require(value != null && value !== JSONObject.NULL) { "MCP input property '$path' cannot be null." }
        val expected = schema.optString("type")
        when (expected) {
            "string" -> require(value is String) { "MCP input '$path' must be a string." }
            "boolean" -> require(value is Boolean) { "MCP input '$path' must be a boolean." }
            "integer" -> require(value is Int || value is Long) { "MCP input '$path' must be an integer." }
            "number" -> require(value is Number && value.toDouble().isFinite()) { "MCP input '$path' must be a finite number." }
            "object" -> {
                require(value is JSONObject) { "MCP input '$path' must be an object." }
                validateObject(schema, value, "$path.", depth + 1)
            }
            "array" -> {
                require(value is JSONArray) { "MCP input '$path' must be an array." }
                require(value.length() <= MAX_ARRAY_ITEMS) { "MCP input '$path' exceeds the array size limit." }
                val itemSchema = schema.optJSONObject("items")
                if (itemSchema != null) {
                    for (index in 0 until value.length()) {
                        validateValue(itemSchema, value.opt(index), "$path[$index]", depth + 1)
                    }
                }
            }
            "", "null" -> Unit
            else -> throw IllegalArgumentException("MCP schema type '$expected' is not supported for '$path'.")
        }
        val enum = schema.optJSONArray("enum")
        if (enum != null) {
            require((0 until enum.length()).any { index -> enum.opt(index) == value }) {
                "MCP input '$path' is not one of the allowed enum values."
            }
        }
        if (value is String) {
            val min = schema.optInt("minLength", 0)
            val max = schema.optInt("maxLength", MAX_STRING_LENGTH)
            require(value.length in min..max && value.length <= MAX_STRING_LENGTH) {
                "MCP input '$path' string length is outside the allowed bounds."
            }
        }
        if (value is Number) {
            val number = value.toDouble()
            if (schema.has("minimum")) require(number >= schema.optDouble("minimum"))
            if (schema.has("maximum")) require(number <= schema.optDouble("maximum"))
        }
    }

    private const val MAX_ARRAY_ITEMS = 500
    private const val MAX_SCHEMA_DEPTH = 16
    private const val MAX_STRING_LENGTH = 16_000
}
