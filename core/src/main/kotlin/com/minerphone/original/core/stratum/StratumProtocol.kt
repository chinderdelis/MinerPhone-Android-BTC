package com.minerphone.original.core.stratum

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

object StratumProtocol {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    fun parse(line: String): StratumEvent {
        val text = line.trim()
        if (text.isEmpty()) {
            return StratumEvent.Malformed(line, "empty line")
        }

        return try {
            parseElement(json.parseToJsonElement(text))
        } catch (error: Exception) {
            StratumEvent.Malformed(
                line,
                error.message ?: error::class.simpleName ?: "parse error"
            )
        }
    }

    fun subscribe(id: Long, userAgent: String): String {
        val params = buildJsonArray {
            add(JsonPrimitive(userAgent))
        }
        return request(id, "mining.subscribe", params).toString()
    }

    fun authorize(id: Long, username: String, password: String): String {
        val params = buildJsonArray {
            add(JsonPrimitive(username))
            add(JsonPrimitive(password))
        }
        return request(id, "mining.authorize", params).toString()
    }

    fun suggestDifficulty(id: Long, difficulty: Double): String {
        val params = buildJsonArray {
            add(JsonPrimitive(difficulty))
        }
        return request(id, "mining.suggest_difficulty", params).toString()
    }

    fun submit(
        id: Long,
        username: String,
        jobId: String,
        extranonce2: String,
        networkTime: String,
        nonce: String
    ): String {
        val params = buildJsonArray {
            add(JsonPrimitive(username))
            add(JsonPrimitive(jobId))
            add(JsonPrimitive(extranonce2))
            add(JsonPrimitive(networkTime))
            add(JsonPrimitive(nonce))
        }
        return request(id, "mining.submit", params).toString()
    }

    fun parseSubscription(result: JsonElement?): StratumSubscription? {
        if (result == null || result is JsonNull) {
            return null
        }

        return try {
            val array = result.jsonArray
            if (array.size < 3) {
                return null
            }

            val details = array[0].jsonArray.map { detail ->
                val pair = detail.jsonArray
                StratumSubscriptionDetail(
                    method = pair[0].jsonPrimitive.content,
                    subscriptionId = pair[1].jsonPrimitive.content
                )
            }

            StratumSubscription(
                extranonce1 = array[1].jsonPrimitive.content,
                extranonce2Size = array[2].jsonPrimitive.int,
                details = details
            )
        } catch (_: Exception) {
            null
        }
    }

    fun parseBooleanResult(result: JsonElement?): Boolean? {
        if (result == null || result is JsonNull) {
            return null
        }
        return try {
            result.jsonPrimitive.booleanOrNull
        } catch (_: Exception) {
            null
        }
    }

    fun isSuccess(response: StratumEvent.Response): Boolean =
        response.error == null || response.error is JsonNull

    private fun parseElement(element: JsonElement): StratumEvent {
        val objectValue = element.jsonObject
        val method = objectValue["method"]?.jsonPrimitive?.contentOrNull
        if (method != null) {
            return parseNotification(method, objectValue["params"])
        }

        return StratumEvent.Response(
            id = objectValue["id"]?.jsonPrimitive?.longOrNull,
            result = objectValue["result"],
            error = objectValue["error"]
        )
    }

    private fun parseNotification(
        method: String,
        paramsElement: JsonElement?
    ): StratumEvent {
        val params = paramsElement?.jsonArray
            ?: return StratumEvent.Notification(method, paramsElement)

        return when (method) {
            "mining.notify" -> parseJob(params)
                ?: StratumEvent.Notification(method, paramsElement)

            "mining.set_difficulty" -> {
                if (params.isEmpty()) {
                    StratumEvent.Notification(method, paramsElement)
                } else {
                    StratumEvent.Difficulty(params[0].jsonPrimitive.double)
                }
            }

            "mining.set_extranonce" -> {
                if (params.size < 2) {
                    StratumEvent.Notification(method, paramsElement)
                } else {
                    StratumEvent.Extranonce(
                        extranonce1 = params[0].jsonPrimitive.content,
                        extranonce2Size = params[1].jsonPrimitive.int
                    )
                }
            }

            "client.show_message", "mining.show_message" -> {
                val text = params.firstOrNull()?.jsonPrimitive?.content
                if (text == null) {
                    StratumEvent.Notification(method, paramsElement)
                } else {
                    StratumEvent.Message(text)
                }
            }

            else -> StratumEvent.Notification(method, paramsElement)
        }
    }

    private fun parseJob(params: JsonArray): StratumEvent.Job? {
        if (params.size < 9) {
            return null
        }

        return try {
            StratumEvent.Job(
                StratumJob(
                    jobId = params[0].jsonPrimitive.content,
                    previousHash = params[1].jsonPrimitive.content,
                    coinbase1 = params[2].jsonPrimitive.content,
                    coinbase2 = params[3].jsonPrimitive.content,
                    merkleBranches = params[4].jsonArray.map {
                        it.jsonPrimitive.content
                    },
                    version = params[5].jsonPrimitive.content,
                    networkBits = params[6].jsonPrimitive.content,
                    networkTime = params[7].jsonPrimitive.content,
                    cleanJobs = params[8].jsonPrimitive.booleanOrNull ?: false
                )
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun request(
        id: Long,
        method: String,
        params: JsonArray
    ): JsonObject = buildJsonObject {
        put("id", JsonPrimitive(id))
        put("method", JsonPrimitive(method))
        put("params", params)
    }
}
