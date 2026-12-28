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

    @Test fun validatesStringPatternsAndArrayBounds() {
        val schema = JSONObject("""{
          "type":"object",
          "properties":{
            "code":{"type":"string","pattern":"^[A-Z]{2,4}$"},
            "items":{"type":"array","minItems":2,"maxItems":3,"uniqueItems":true,"items":{"type":"integer"}}
          }
        }""")
        McpToolInputSchemaValidator.validate(
            schema,
            JSONObject("""{"code":"AB12","items":[1,2]}""")
        )
        assertTrue(runCatching {
            McpToolInputSchemaValidator.validate(schema, JSONObject("""{"code":"ab12","items":[1,2]}"""))
        }.isFailure)
        assertTrue(runCatching {
            McpToolInputSchemaValidator.validate(schema, JSONObject("""{"code":"AB12","items":[1,1]}"""))
        }.isFailure)
        assertTrue(runCatching {
            McpToolInputSchemaValidator.validate(schema, JSONObject("""{"code":"AB12","items":[1]}"""))
        }.isFailure)
    }

    @Test fun validatesAdditionalPropertySchemasAndSchemaCompositions() {
        val schema = JSONObject("""{
          "type":"object",
          "properties":{"payload":{"type":"object","additionalProperties":{"type":"string","minLength":2}}},
          "required":["payload"],
          "anyOf":[
            {"properties":{"mode":{"type":"string","const":"fast"}}},
            {"properties":{"mode":{"type":"integer","minimum":1}}}
          ]
        }""")
        McpToolInputSchemaValidator.validate(
            schema,
            JSONObject("""{"payload":{"note":"ok"},"mode":"fast"}""")
        )
        assertTrue(runCatching {
            McpToolInputSchemaValidator.validate(
                schema,
                JSONObject("""{"payload":{"note":"x"},"mode":"fast"}""")
            )
        }.isFailure)
        assertTrue(runCatching {
            McpToolInputSchemaValidator.validate(
                schema,
                JSONObject("""{"payload":{"note":"ok"},"mode":false}""")
            )
        }.isFailure)
    }

    @Test fun rejectsMalformedNumericAndPatternConstraints() {
        val malformed = listOf(
            JSONObject("""{"type":"string","minimum":"0"}"""),
            JSONObject("""{"type":"string","multipleOf":0}"""),
            JSONObject("""{"type":"string","minLength":-1}"""),
            JSONObject("""{"type":"array","maxItems":-1}"""),
            JSONObject("""{"type":"string","pattern":42}"""),
            JSONObject("""{"type":"array","uniqueItems":"true"}""")
        )
        malformed.forEach { schema ->
            assertTrue(schema.toString(), runCatching {
                McpToolInputSchemaValidator.validate(schema, JSONObject())
            }.isFailure)
        }
    }

    @Test fun rejectsMalformedSchemaKeywordShapes() {
        val malformed = listOf(
            JSONObject("""{"type":42}"""),
            JSONObject("""{"type":"object","required":"query"}"""),
            JSONObject("""{"type":"object","properties":[]}"""),
            JSONObject("""{"type":"object","additionalProperties":"yes"}"""),
            JSONObject("""{"type":"object","items":"string"}"""),
            JSONObject("""{"type":"object","anyOf":{}}"""),
            JSONObject("""{"type":"object","enum":[]}"""),
            JSONObject("""{"type":"object","minProperties":3,"maxProperties":1}""")
        )
        malformed.forEach { schema ->
            assertTrue(schema.toString(), runCatching {
                McpToolInputSchemaValidator.validate(schema, JSONObject())
            }.isFailure)
        }
    }

    @Test fun rejectsUnsupportedOrPathologicallyDeepSchemas() {
        val unsupported = JSONObject("""{
          "type":"object",
          "patternProperties":{"^secret":{"type":"string"}}
        }""")
        assertTrue(runCatching {
            McpToolInputSchemaValidator.validate(unsupported, JSONObject())
        }.isFailure)

        var nested = JSONObject("""{"type":"string"}""")
        repeat(18) {
            nested = JSONObject()
                .put("type", "object")
                .put("properties", JSONObject().put("next", nested))
        }
        assertTrue(runCatching {
            McpToolInputSchemaValidator.validate(
                JSONObject().put("type", "object").put("properties", JSONObject().put("root", nested)),
                JSONObject("""{"root":{}}""")
            )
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
