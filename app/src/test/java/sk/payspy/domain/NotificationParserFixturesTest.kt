package sk.payspy.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationParserFixturesTest {
    @Test fun `F1-02 all fixtures match`() {
        var real = 0
        var synthetic = 0
        for (name in listOf("tatra", "monobank", "sense")) {
            val stream = javaClass.classLoader!!.getResourceAsStream("notifications/$name.json")
            assertTrue("missing fixture $name", stream != null)
            val arr = Json.parseToJsonElement(stream!!.bufferedReader(Charsets.UTF_8).readText()) as JsonArray
            assertTrue("$name needs >= 5 entries", arr.size >= 5)
            for (el in arr) {
                val o = el.jsonObject
                val id = o["id"]!!.jsonPrimitive.content
                if (o["synthetic"]!!.jsonPrimitive.boolean) synthetic++ else real++
                val title = o["title"]!!.jsonPrimitive.content
                val text = o["text"]!!.jsonPrimitive.content
                val exp = o["expected"]
                val expected: ParseResult = if (exp == null || exp is JsonNull) {
                    ParseResult.Unrecognized
                } else {
                    val e = exp.jsonObject
                    ParseResult.Parsed(
                        e["amountMinor"]!!.jsonPrimitive.long,
                        Currency.valueOf(e["currency"]!!.jsonPrimitive.content),
                        e["merchant"]!!.jsonPrimitive.content,
                    )
                }
                assertEquals("fixture $id", expected, NotificationParser.parse(title, text))
            }
        }
        println("Fixtures: real=$real synthetic=$synthetic")
    }
}
