package com.minerphone.original.core.stratum

import com.minerphone.original.core.mining.Target
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StratumSessionTest {
    private val subscriptionResult = Json.parseToJsonElement(
        """[[["mining.set_difficulty","sub-1"]],"extranonce-1",4]"""
    )

    private fun testJob() = StratumJob(
        jobId = "job-1",
        previousHash = "00ff",
        coinbase1 = "0102",
        coinbase2 = "0304",
        merkleBranches = emptyList(),
        version = "20000000",
        networkBits = "1d00ffff",
        networkTime = "5f5e1000",
        cleanJobs = true
    )

    @Test
    fun performsHandshakeAndSubmit() {
        val sent = mutableListOf<String>()
        val session = StratumSession(
            username = "worker",
            password = "x",
            userAgent = "MinerPhoneOriginal/test",
            suggestedDifficulty = 0.001,
            send = sent::add
        )

        session.onConnected()
        assertEquals(StratumSession.State.SUBSCRIBING, session.state)
        assertEquals("mining.subscribe", methodOf(sent[0]))
        assertEquals("1", idOf(sent[0]))

        session.onEvent(
            StratumEvent.Response(1, subscriptionResult, null)
        )
        assertEquals(StratumSession.State.AUTHORIZING, session.state)
        assertEquals("mining.authorize", methodOf(sent[1]))
        assertEquals("2", idOf(sent[1]))
        assertEquals("extranonce-1", session.subscription!!.extranonce1)
        assertEquals(4, session.subscription!!.extranonce2Size)

        session.onEvent(
            StratumEvent.Response(2, JsonPrimitive(true), null)
        )
        assertEquals(StratumSession.State.READY, session.state)
        assertTrue(session.isReady)
        assertEquals("mining.suggest_difficulty", methodOf(sent[2]))
        assertEquals("3", idOf(sent[2]))

        session.onEvent(StratumEvent.Difficulty(0.001))
        assertEquals(0.001, session.difficulty!!, 0.0000001)
        assertEquals(Target.fromDifficulty(0.001), session.target)

        session.onEvent(StratumEvent.Job(testJob()))
        assertEquals("job-1", session.currentJob!!.jobId)
        assertEquals(1L, session.jobsReceived)

        val submitId = session.submit(
            extranonce2 = "00000001",
            networkTime = "5f5e1000",
            nonce = "1dac2b7c"
        )
        assertEquals(4L, submitId)
        assertEquals("mining.submit", methodOf(sent[3]))
        val params = paramsOf(sent[3])
        assertEquals("worker", params[0].jsonPrimitive.content)
        assertEquals("job-1", params[1].jsonPrimitive.content)
        assertEquals("00000001", params[2].jsonPrimitive.content)
        assertEquals("5f5e1000", params[3].jsonPrimitive.content)
        assertEquals("1dac2b7c", params[4].jsonPrimitive.content)
    }

    @Test
    fun authorizeRejectionFailsSession() {
        val sent = mutableListOf<String>()
        val session = StratumSession("worker", "x", send = sent::add)

        session.onConnected()
        session.onEvent(StratumEvent.Response(1, subscriptionResult, null))
        session.onEvent(
            StratumEvent.Response(2, JsonPrimitive(false), null)
        )

        assertEquals(StratumSession.State.FAILED, session.state)
        assertEquals("authorize rejected", session.lastMessage)
    }

    @Test
    fun subscribeRejectionFailsSession() {
        val sent = mutableListOf<String>()
        val session = StratumSession("worker", "x", send = sent::add)

        session.onConnected()
        session.onEvent(
            StratumEvent.Response(
                1,
                null,
                Json.parseToJsonElement("""[20,"Other/Unknown",null]""")
            )
        )

        assertEquals(StratumSession.State.FAILED, session.state)
    }

    @Test
    fun submitIsIgnoredBeforeReady() {
        val sent = mutableListOf<String>()
        val session = StratumSession("worker", "x", send = sent::add)

        session.onConnected()
        session.onEvent(StratumEvent.Job(testJob()))

        assertNull(session.submit("00000001", "5f5e1000", "1dac2b7c"))
    }

    @Test
    fun disconnectClearsCurrentJob() {
        val sent = mutableListOf<String>()
        val session = StratumSession("worker", "x", send = sent::add)

        session.onConnected()
        session.onEvent(StratumEvent.Job(testJob()))
        assertEquals("job-1", session.currentJob!!.jobId)

        session.onDisconnected()
        assertEquals(StratumSession.State.DISCONNECTED, session.state)
        assertNull(session.currentJob)
    }

    @Test
    fun extranonceNotificationUpdatesSubscription() {
        val sent = mutableListOf<String>()
        val session = StratumSession("worker", "x", send = sent::add)

        session.onConnected()
        session.onEvent(StratumEvent.Extranonce("abcd", 8))

        assertEquals("abcd", session.subscription!!.extranonce1)
        assertEquals(8, session.subscription!!.extranonce2Size)
    }

    @Test
    fun malformedMessageIsRecorded() {
        val sent = mutableListOf<String>()
        val session = StratumSession("worker", "x", send = sent::add)

        session.onEvent(StratumEvent.Malformed("{bad", "syntax error"))

        assertEquals("Malformed message: syntax error", session.lastMessage)
    }


    @Test
    fun tracksAcceptedAndRejectedShares() {
        val sent = mutableListOf<String>()
        val results = mutableListOf<ShareResult>()
        val session = StratumSession(
            username = "worker",
            password = "x",
            send = sent::add,
            onShareResult = results::add
        )

        session.onConnected()
        session.onEvent(StratumEvent.Response(1, subscriptionResult, null))
        session.onEvent(StratumEvent.Response(2, JsonPrimitive(true), null))

        val acceptedId = session.submit(
            jobId = "job-1",
            extranonce2 = "00000001",
            networkTime = "5f5e1000",
            nonce = "1dac2b7c"
        )!!
        session.onEvent(
            StratumEvent.Response(acceptedId, JsonPrimitive(true), null)
        )

        val rejectedId = session.submit(
            jobId = "job-2",
            extranonce2 = "00000002",
            networkTime = "5f5e1001",
            nonce = "1dac2b7d"
        )!!
        session.onEvent(
            StratumEvent.Response(rejectedId, JsonPrimitive(false), null)
        )

        assertEquals(2L, session.sharesSubmitted)
        assertEquals(1L, session.sharesAccepted)
        assertEquals(1L, session.sharesRejected)
        assertEquals(2, results.size)
        assertEquals(true, results[0].accepted)
        assertEquals(false, results[1].accepted)
        assertEquals("job-2", results[1].submission.jobId)
    }

    private fun methodOf(line: String): String =
        Json.parseToJsonElement(line).jsonObject["method"]!!.jsonPrimitive.content

    private fun idOf(line: String): String =
        Json.parseToJsonElement(line).jsonObject["id"]!!.jsonPrimitive.content

    private fun paramsOf(line: String) =
        Json.parseToJsonElement(line).jsonObject["params"]!!.jsonArray
}
