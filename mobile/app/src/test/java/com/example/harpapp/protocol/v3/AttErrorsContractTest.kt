package com.example.harpapp.protocol.v3

import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class AttErrorsContractTest(
    @Suppress("unused") private val name: String,
    private val entry: JsonObject
) {

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun entries(): List<Array<Any>> =
            TestVectors.attMapping.map { arrayOf(it.get("name").asString, it) }
    }

    private val attError get() = entry.get("att_error").asInt

    private val statusCode: Int?
        get() = entry.get("status_code").takeUnless { it.isJsonNull }?.asInt

    private val statusName: String?
        get() = entry.get("status").takeUnless { it.isJsonNull }?.asString

    @Test
    fun attErrorMapsToStatus() {
        assertEquals(statusCode, AttErrors.toStatusCode(attError))
    }

    @Test
    fun statusMapsToAttError() {
        val code = statusCode
        assumeTrue(code != null)

        assertEquals(attError, AttErrors.fromStatus(code!!))
    }

    @Test
    fun statusNameMatchesCode() {
        val name = statusName
        if (name == null) {
            assertNull(statusCode?.let { StatusCode.fromCode(it) })
        } else {
            assertEquals(statusCode, StatusCode.valueOf(name).code)
        }
    }
}
