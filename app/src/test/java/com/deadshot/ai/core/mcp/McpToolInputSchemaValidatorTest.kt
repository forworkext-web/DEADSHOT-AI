package com.deadshot.ai.core.mcp

import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

class McpToolInputSchemaValidatorTest {
    @Test fun acceptsAValidObjectMatchingRequiredAndPropertyTypes() {
        val schema = JSONObject("""{
          "type":"object",
          "required":["query","limit"],
          "additionalProperties":false,
          "properties":{
            "query":{"type":"string","minLength":1,"maxLength":100},
            "limit":{"type":"integer","minimum":1,"maximum":20}
          }
        }""")
        McpToolInputSchemaValidator.validate(schema, JSONObject("""{"query":"weather","limit":5}"""))
    }

    @Test fun rejectsMissingRequiredProperty() {
        val schema = JSONObject("""{"type":"object","required":["query"],"properties":{"query":{"type":"string"}}}""")
        assertTrue(runCatching { McpToolInputSchemaValidator.validate(schema, JSONObject()) }.isFailure)
    }

    @Test fun rejectsUnexpectedPropertyWhenAdditionalPropertiesAreDisabled() {
        val schema = JSONObject("""{"type":"object","additionalProperties":false,"properties":{"query":{"type":"string"}}}""")
        assertTrue(runCatching {
            McpToolInputSchemaValidator.validate(schema, JSONObject("""{"query":"x","secret":"y"}"""))
        }.isFailure)
    }

    @Test fun rejectsWrongPropertyTypeAndOutOfRangeValues() {
        val schema = JSONObject("""{"type":"object","properties":{"count":{"type":"integer","minimum":1,"maximum":3}}}""")
        assertTrue(runCatching {
            McpToolInputSchemaValidator.validate(schema, JSONObject("""{"count":"2"}"""))
        }.isFailure)
        assertTrue(runCatching {
            McpToolInputSchemaValidator.validate(schema, JSONObject("""{"count":4}"""))
        }.isFailure)
    }
}
