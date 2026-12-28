package com.deadshot.ai.core.mcp

import org.json.JSONArray
import org.json.JSONObject

/**
 * Bounded JSON Schema subset for MCP tool inputs.
 *
 * Supported assertions are checked recursively. Unsupported validation keywords fail
 * closed instead of being silently ignored and allowing values the server schema forbids.
 */
object McpToolInputSchemaValidator {
    fun validate(schema: JSONObject, input: JSONObject) {
        require(schema.toString().length <= MAX_SCHEMA_CHARS) {
            "MCP input schema exceeds the supported size limit."
        }
        require(typeNames(schema.opt("type")).let { it.isEmpty() || "object" in it }) {
            "MCP tool input schema must describe a JSON object."
        }
        ensureSupportedSchema(schema, "$", depth = 0)
        validateCompositions(schema, input, "$", depth = 0)
        validateObject(schema, input, "$", depth = 0)
    }

    private fun validateObject(schema: JSONObject, value: JSONObject, path: String, depth: Int) {
        checkDepth(depth)
        rejectUnsupportedKeywords(schema, path)

        val required = schema.optJSONArray("required") ?: JSONArray()
        require(required.length() <= MAX_PROPERTIES) { "MCP schema '$path' declares too many required properties." }
        val requiredNames = (0 until required.length()).map { index ->
            required.opt(index) as? String
                ?: throw IllegalArgumentException("MCP schema '$path' required entries must be strings.")
        }
        require(requiredNames.all { it.isNotBlank() } && requiredNames.distinct().size == requiredNames.size) {
            "MCP schema '$path' contains empty or duplicate required property names."
        }
        requiredNames.forEach { name ->
            require(value.has(name) && !value.isNull(name)) {
                "MCP input is missing required property '$path$name'."
            }
        }

        val minProperties = integerKeyword(schema, "minProperties", 0)
        val maxProperties = integerKeyword(schema, "maxProperties", MAX_PROPERTIES)
        require(minProperties >= 0 && maxProperties >= minProperties &&
            value.length() in minProperties..maxProperties
        ) {
            "MCP input '$path' has a property count outside the allowed bounds."
        }
        require(value.length() <= MAX_PROPERTIES) { "MCP input '$path' contains too many properties." }

        val properties = schema.optJSONObject("properties") ?: JSONObject()
        require(properties.length() <= MAX_PROPERTIES) { "MCP schema '$path' declares too many properties." }
        val additional = schema.opt("additionalProperties")
        for (key in value.keys().asSequence().toList()) {
            val propertySchema = properties.optJSONObject(key)
            when {
                propertySchema != null -> validateValue(propertySchema, value.opt(key), "$path$key", depth + 1)
                additional is JSONObject -> validateValue(additional, value.opt(key), "$path$key", depth + 1)
                additional == false -> throw IllegalArgumentException(
                    "MCP input contains undeclared property '$path$key'."
                )
                additional == null || additional == true -> Unit
                else -> throw IllegalArgumentException("MCP schema '$path' has an invalid additionalProperties value.")
            }
        }
    }

    private fun validateValue(schema: JSONObject, value: Any?, path: String, depth: Int) {
        checkDepth(depth)
        rejectUnsupportedKeywords(schema, path)
        validateCompositions(schema, value, path, depth)

        val expectedTypes = typeNames(schema.opt("type"))
        if (expectedTypes.isNotEmpty()) {
            require(expectedTypes.any { matchesType(it, value) }) {
                "MCP input '$path' must match one of the allowed types: ${expectedTypes.joinToString()}."
            }
        }

        if (value == null || value === JSONObject.NULL) {
            require(expectedTypes.isEmpty() || "null" in expectedTypes) {
                "MCP input '$path' cannot be null."
            }
            validateEnumAndConst(schema, value, path)
            return
        }

        when (value) {
            is JSONObject -> validateObject(schema, value, "$path.", depth + 1)
            is JSONArray -> validateArray(schema, value, path, depth + 1)
            is String -> validateString(schema, value, path)
            is Number -> validateNumber(schema, value, path)
        }
        validateEnumAndConst(schema, value, path)
    }

    private fun validateArray(schema: JSONObject, value: JSONArray, path: String, depth: Int) {
        checkDepth(depth)
        val min = schema.optInt("minItems", 0)
        val max = schema.optInt("maxItems", MAX_ARRAY_ITEMS)
        require(min >= 0 && max >= min && value.length() in min..max && value.length() <= MAX_ARRAY_ITEMS) {
            "MCP input '$path' array length is outside the allowed bounds."
        }
        if (schema.optBoolean("uniqueItems", false)) {
            val encoded = (0 until value.length()).map { canonicalValue(value.opt(it)) }
            require(encoded.distinct().size == encoded.size) {
                "MCP input '$path' must not contain duplicate items."
            }
        }
        when (val items = schema.opt("items")) {
            is JSONObject -> for (index in 0 until value.length()) {
                validateValue(items, value.opt(index), "$path[$index]", depth + 1)
            }
            false -> require(value.length() == 0) {
                "MCP input '$path' does not allow array items."
            }
            null, true -> Unit
            else -> throw IllegalArgumentException("MCP schema '$path' has an invalid items value.")
        }
    }

    private fun validateString(schema: JSONObject, value: String, path: String) {
        val min = schema.optInt("minLength", 0)
        val max = schema.optInt("maxLength", MAX_STRING_LENGTH)
        require(min >= 0 && max >= min && value.length in min..max && value.length <= MAX_STRING_LENGTH) {
            "MCP input '$path' string length is outside the allowed bounds."
        }
        if (schema.has("pattern")) {
            val pattern = schema.optString("pattern")
            require(pattern.length in 1..MAX_PATTERN_LENGTH && '(' !in pattern && ')' !in pattern) {
                "MCP schema '$path' has an empty, oversized or unsupported string pattern."
            }
            val regex = runCatching { Regex(pattern) }.getOrElse {
                throw IllegalArgumentException("MCP schema '$path' contains an invalid string pattern.")
            }
            require(regex.containsMatchIn(value)) {
                "MCP input '$path' does not match the required pattern."
            }
        }
    }

    private fun validateNumber(schema: JSONObject, value: Number, path: String) {
        val number = value.toDouble()
        require(number.isFinite()) { "MCP input '$path' must be a finite number." }
        if (schema.has("minimum")) require(number >= schema.optDouble("minimum"))
        if (schema.has("maximum")) require(number <= schema.optDouble("maximum"))
        if (schema.has("exclusiveMinimum")) require(number > schema.optDouble("exclusiveMinimum"))
        if (schema.has("exclusiveMaximum")) require(number < schema.optDouble("exclusiveMaximum"))
        if (schema.has("multipleOf")) {
            val divisor = schema.optDouble("multipleOf")
            require(divisor.isFinite() && divisor > 0.0 && kotlin.math.abs(number / divisor - kotlin.math.round(number / divisor)) < 1e-9) {
                "MCP input '$path' is not a permitted multiple."
            }
        }
    }

    private fun validateEnumAndConst(schema: JSONObject, value: Any?, path: String) {
        val enum = schema.optJSONArray("enum")
        if (enum != null) {
            require((0 until enum.length()).any { index -> structurallyEqual(enum.opt(index), value) }) {
                "MCP input '$path' is not one of the allowed enum values."
            }
        }
        if (schema.has("const")) {
            require(structurallyEqual(schema.opt("const"), value)) {
                "MCP input '$path' does not match its required constant."
            }
        }
    }

    private fun validateCompositions(schema: JSONObject, value: Any?, path: String, depth: Int) {
        schema.optJSONArray("allOf")?.let { branches ->
            for (index in 0 until branches.length()) {
                val branch = branches.optJSONObject(index)
                    ?: throw IllegalArgumentException("MCP schema '$path' contains an invalid allOf branch.")
                validateValue(branch, value, path, depth + 1)
            }
        }
        schema.optJSONArray("anyOf")?.let { branches ->
            require(branches.length() in 1..MAX_SCHEMA_BRANCHES) { "MCP schema '$path' has an invalid anyOf list." }
            val matches = (0 until branches.length()).count { index ->
                val branch = branches.optJSONObject(index) ?: return@count false
                runCatching { validateValue(branch, value, path, depth + 1) }.isSuccess
            }
            require(matches > 0) { "MCP input '$path' does not match any allowed schema branch." }
        }
        schema.optJSONArray("oneOf")?.let { branches ->
            require(branches.length() in 1..MAX_SCHEMA_BRANCHES) { "MCP schema '$path' has an invalid oneOf list." }
            val matches = (0 until branches.length()).count { index ->
                val branch = branches.optJSONObject(index) ?: return@count false
                runCatching { validateValue(branch, value, path, depth + 1) }.isSuccess
            }
            require(matches == 1) { "MCP input '$path' must match exactly one schema branch." }
        }
    }

    private fun typeNames(raw: Any?): List<String> = when (raw) {
        is String -> listOf(raw)
        is JSONArray -> (0 until raw.length()).map { raw.optString(it) }
        else -> emptyList()
    }.also { types ->
        require(types.all { it in SUPPORTED_TYPES }) {
            "MCP schema contains an unsupported JSON value type."
        }
    }

    private fun matchesType(type: String, value: Any?): Boolean = when (type) {
        "null" -> value == null || value === JSONObject.NULL
        "object" -> value is JSONObject
        "array" -> value is JSONArray
        "string" -> value is String
        "boolean" -> value is Boolean
        "integer" -> value is Number && value.toDouble().isFinite() && value.toDouble() % 1.0 == 0.0
        "number" -> value is Number && value.toDouble().isFinite()
        else -> false
    }

    private fun structurallyEqual(left: Any?, right: Any?): Boolean = when {
        left is JSONObject && right is JSONObject -> left.toString() == right.toString()
        left is JSONArray && right is JSONArray -> left.toString() == right.toString()
        else -> left == right
    }

    private fun canonicalValue(value: Any?): String = when (value) {
        is JSONObject -> JSONObject(value.toString()).toString()
        is JSONArray -> JSONArray(value.toString()).toString()
        else -> value.toString()
    }

    private fun ensureSupportedSchema(schema: JSONObject, path: String, depth: Int) {
        checkDepth(depth)
        rejectUnsupportedKeywords(schema, path)

        if (schema.has("type")) {
            require(typeNames(schema.opt("type")).isNotEmpty()) {
                "MCP schema '$path' has an empty or invalid type declaration."
            }
        }
        if (schema.has("required")) {
            require(schema.opt("required") is JSONArray) {
                "MCP schema '$path' required must be an array."
            }
        }
        if (schema.has("properties")) {
            require(schema.opt("properties") is JSONObject) {
                "MCP schema '$path' properties must be an object."
            }
        }
        if (schema.has("additionalProperties")) {
            val additional = schema.opt("additionalProperties")
            require(additional is Boolean || additional is JSONObject) {
                "MCP schema '$path' additionalProperties must be a boolean or schema object."
            }
        }
        if (schema.has("items")) {
            val items = schema.opt("items")
            require(items is Boolean || items is JSONObject) {
                "MCP schema '$path' items must be a boolean or schema object."
            }
        }
        listOf("allOf", "anyOf", "oneOf").forEach { keyword ->
            if (schema.has(keyword)) {
                require(schema.opt(keyword) is JSONArray) {
                    "MCP schema '$path' $keyword must be an array."
                }
            }
        }
        if (schema.has("enum")) {
            val enum = schema.optJSONArray("enum")
            require(enum != null && enum.length() in 1..MAX_ENUM_VALUES) {
                "MCP schema '$path' enum must contain between 1 and $MAX_ENUM_VALUES values."
            }
        }
        integerKeyword(schema, "minProperties", 0)
        integerKeyword(schema, "maxProperties", MAX_PROPERTIES)
        integerKeyword(schema, "minLength", 0)
        integerKeyword(schema, "maxLength", MAX_STRING_LENGTH)
        integerKeyword(schema, "minItems", 0)
        integerKeyword(schema, "maxItems", MAX_ARRAY_ITEMS)

        for (keyword in setOf("minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum", "multipleOf")) {
            if (schema.has(keyword)) {
                val raw = schema.opt(keyword)
                require(raw is Number && raw.toDouble().isFinite()) {
                    "MCP schema '$path' keyword '$keyword' must be a finite number."
                }
                if (keyword == "multipleOf") {
                    require(raw.toDouble() > 0.0) { "MCP schema '$path' multipleOf must be positive." }
                }
            }
        }
        if (schema.has("pattern")) {
            val pattern = schema.opt("pattern")
            require(pattern is String && pattern.length in 1..MAX_PATTERN_LENGTH &&
                '(' !in pattern && ')' !in pattern
            ) {
                "MCP schema '$path' pattern must be a bounded safe string."
            }
        }
        if (schema.has("uniqueItems")) {
            require(schema.opt("uniqueItems") is Boolean) {
                "MCP schema '$path' uniqueItems must be a boolean."
            }
        }
        schema.optJSONArray("required")?.let { required ->
            val names = (0 until required.length()).map { required.opt(it) }
            require(names.all { it is String && it.isNotBlank() } &&
                names.distinct().size == names.size && names.size <= MAX_PROPERTIES
            ) {
                "MCP schema '$path' required must contain unique nonblank property names."
            }
        }

        schema.optJSONObject("properties")?.let { properties ->
            require(properties.length() <= MAX_PROPERTIES) {
                "MCP schema '$path' declares too many properties."
            }
            for (key in properties.keys()) {
                val child = properties.optJSONObject(key)
                    ?: throw IllegalArgumentException("MCP schema '$path$key' is not an object.")
                ensureSupportedSchema(child, "$path$key.", depth + 1)
            }
        }

        (schema.opt("additionalProperties") as? JSONObject)?.let {
            ensureSupportedSchema(it, "$path*", depth + 1)
        }
        (schema.opt("items") as? JSONObject)?.let {
            ensureSupportedSchema(it, "$path[]", depth + 1)
        }
        for (composition in listOf("allOf", "anyOf", "oneOf")) {
            schema.optJSONArray(composition)?.let { branches ->
                require(branches.length() in 1..MAX_SCHEMA_BRANCHES) {
                    "MCP schema '$path' has an invalid $composition list."
                }
                for (index in 0 until branches.length()) {
                    val branch = branches.optJSONObject(index)
                        ?: throw IllegalArgumentException("MCP schema '$path' contains an invalid $composition branch.")
                    ensureSupportedSchema(branch, "$path$composition[$index].", depth + 1)
                }
            }
        }
    }

    private fun integerKeyword(schema: JSONObject, key: String, default: Int): Int {
        if (!schema.has(key)) return default
        val raw = schema.opt(key)
        require(raw is Number && raw.toDouble().isFinite() && raw.toDouble() % 1.0 == 0.0 &&
            raw.toDouble() in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()
        ) {
            "MCP schema keyword '$key' must be a 32-bit integer."
        }
        return (raw as Number).toInt()
    }

    private fun rejectUnsupportedKeywords(schema: JSONObject, path: String) {
        val unsupported = UNSUPPORTED_KEYWORDS.firstOrNull { schema.has(it) }
        require(unsupported == null) {
            "MCP schema '$path' uses unsupported validation keyword '$unsupported'; execution is blocked."
        }
    }

    private fun checkDepth(depth: Int) {
        require(depth <= MAX_NESTING_DEPTH) {
            "MCP schema/input nesting exceeds the supported depth."
        }
    }

    private val SUPPORTED_TYPES = setOf("object", "array", "string", "boolean", "integer", "number", "null")
    private val UNSUPPORTED_KEYWORDS = setOf(
        "prefixItems", "patternProperties", "dependentSchemas", "contains",
        "propertyNames", "unevaluatedProperties", "unevaluatedItems",
        "if", "then", "else", "not"
    )
    private const val MAX_ARRAY_ITEMS = 500
    private const val MAX_PROPERTIES = 250
    private const val MAX_STRING_LENGTH = 16_000
    private const val MAX_PATTERN_LENGTH = 256
    private const val MAX_SCHEMA_CHARS = 64 * 1024
    private const val MAX_NESTING_DEPTH = 16
    private const val MAX_SCHEMA_BRANCHES = 16
    private const val MAX_ENUM_VALUES = 256
}
