package com.minerphone.original.core.stratum

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StratumProtocolTest {
    @Test
    fun parsesMiningNotify() {
        val line = """
            {"id":null,"method":"mining.notify","params":[
            "job-1","00ff","0102","0304",["aa","bb"],
            "20000000","1d00ffff","5f5e1000",true]}
        """.trimIndent()

        val event = StratumProtocol.parse(line)
        assertTrue(event is StratumEvent.Job)
        val job = (event as StratumEvent.Job).job

        assertEquals("job-1", job.jobId)
        assertEquals("00ff", job.previousHash)
        assertEquals("0102", job.coinbase1)
        assertEquals("0304", job.coinbase2)
        assertEquals(listOf("aa", "bb"), job.merkleBranches)
        assertEquals("20000000", job.version)
        assertEquals("1d00ffff", job.networkBits)
        assertEquals("5f5e1000", job.networkTime)
        assertTrue(job.cleanJobs)
    }

    @Test
    fun parsesDifficulty() {
        val event = StratumProtocol.parse(
            """{"id":null,"method":"mining.set_difficulty","params":[0.001]}"""
        )
        assertTrue(event is StratumEvent.Difficulty)
        assertEquals(0.001, (event as StratumEvent.Difficulty).difficulty, 0.0000001)
    }

    @Test
    fun parsesExtranonce() {
        val event = StratumProtocol.parse(
            """{"id":null,"method":"mining.set_extranonce","params":["abcd",4]}"""
        )
        assertTrue(event is StratumEvent.Extranonce)
        val extranonce = event as StratumEvent.Extranonce
        assertEquals("abcd", extranonce.extranonce1)
        assertEquals(4, extranonce.extranonce2Size)
    }

    @Test
    fun parsesSuccessfulResponse() {
        val event = StratumProtocol.parse(
            """{"id":1,"result":true,"error":null}"""
        )
        assertTrue(event is StratumEvent.Response)
        val response = event as StratumEvent.Response
        assertEquals(1L, response.id)
        assertTrue(StratumProtocol.isSuccess(response))
        assertEquals(true, StratumProtocol.parseBooleanResult(response.result))
    }

    @Test
    fun parsesErrorResponse() {
        val event = StratumProtocol.parse(
            """{"id":2,"result":null,"error":[20,"Other/Unknown",null]}"""
        )
        assertTrue(event is StratumEvent.Response)
        val response = event as StratumEvent.Response
        assertFalse(StratumProtocol.isSuccess(response))
        assertNull(StratumProtocol.parseBooleanResult(response.result))
    }

    @Test
    fun parsesSubscriptionResult() {
        val event = StratumProtocol.parse(
            """{"id":1,"result":[[["mining.set_difficulty","sub-1"],""" +
                """["mining.notify","sub-2"]],"extranonce-1",4],"error":null}"""
        )
        assertTrue(event is StratumEvent.Response)
        val subscription = StratumProtocol.parseSubscription(
            (event as StratumEvent.Response).result
        )

        assertNotNull(subscription)
        assertEquals("extranonce-1", subscription!!.extranonce1)
        assertEquals(4, subscription.extranonce2Size)
        assertEquals(2, subscription.details.size)
        assertEquals("mining.notify", subscription.details[1].method)
    }

    @Test
    fun buildsSubscribeRequest() {
        val request = Json.parseToJsonElement(
            StratumProtocol.subscribe(7, "MinerPhoneOriginal/test")
        ).jsonObject

        assertEquals("7", request["id"]!!.jsonPrimitive.content)
        assertEquals("mining.subscribe", request["method"]!!.jsonPrimitive.content)
        assertEquals(
            "MinerPhoneOriginal/test",
            request["params"]!!.jsonArray[0].jsonPrimitive.content
        )
    }

    @Test
    fun buildsAuthorizeRequest() {
        val request = Json.parseToJsonElement(
            StratumProtocol.authorize(8, "worker", "x")
        ).jsonObject
        val params = request["params"]!!.jsonArray

        assertEquals("mining.authorize", request["method"]!!.jsonPrimitive.content)
        assertEquals("worker", params[0].jsonPrimitive.content)
        assertEquals("x", params[1].jsonPrimitive.content)
    }

    @Test
    fun buildsSuggestDifficultyRequest() {
        val request = Json.parseToJsonElement(
            StratumProtocol.suggestDifficulty(9, 0.001)
        ).jsonObject
        assertEquals(
            "mining.suggest_difficulty",
            request["method"]!!.jsonPrimitive.content
        )
        assertEquals("0.001", request["params"]!!.jsonArray[0].jsonPrimitive.content)
    }

    @Test
    fun buildsSubmitRequest() {
        val request = Json.parseToJsonElement(
            StratumProtocol.submit(
                id = 10,
                username = "worker",
                jobId = "job-1",
                extranonce2 = "00000001",
                networkTime = "5f5e1000",
                nonce = "1dac2b7c"
            )
        ).jsonObject
        val params = request["params"]!!.jsonArray

        assertEquals("mining.submit", request["method"]!!.jsonPrimitive.content)
        assertEquals("worker", params[0].jsonPrimitive.content)
        assertEquals("job-1", params[1].jsonPrimitive.content)
        assertEquals("00000001", params[2].jsonPrimitive.content)
        assertEquals("5f5e1000", params[3].jsonPrimitive.content)
        assertEquals("1dac2b7c", params[4].jsonPrimitive.content)
    }

    @Test
    fun unknownMethodBecomesNotification() {
        val event = StratumProtocol.parse(
            """{"id":null,"method":"mining.ping","params":[]}"""
        )
        assertTrue(event is StratumEvent.Notification)
        assertEquals("mining.ping", (event as StratumEvent.Notification).method)
    }

    @Test
    fun malformedLineDoesNotThrow() {
        val event = StratumProtocol.parse("{not-json")
        assertTrue(event is StratumEvent.Malformed)
    }
}
