package dev.maagent.handoff

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import dev.maagent.domain.LocalPlanner
import dev.maagent.domain.engine.TaskEngine
import java.io.StringReader

/** Decode the complete provider reply into the same bounded commands the local planner previews. */
internal object SuggestedPlan {
    fun commands(reply: String): String? {
        if (reply.length !in 1..6000) return null
        return try {
            JsonReader(StringReader(reply)).use { reader ->
                reader.strictness = Strictness.STRICT
                reader.beginObject()
                if (reader.nextName() != "steps") return null
                val commands = mutableListOf<String>()
                val planner = LocalPlanner()
                reader.beginArray()
                while (reader.hasNext()) {
                    if (commands.size == TaskEngine.MAX_STEPS) return null
                    reader.beginObject()
                    val command = when (reader.nextName()) {
                        "research" -> {
                            if (reader.peek() != JsonToken.STRING) return null
                            "research: ${reader.nextString()}"
                        }
                        "note" -> {
                            if (reader.peek() != JsonToken.STRING) return null
                            val note = reader.nextString()
                            if (note != note.trim() || note.any { Character.getType(it) == Character.FORMAT.toInt() }) return null
                            "note: $note"
                        }
                        "focus" -> {
                            if (reader.peek() != JsonToken.NUMBER) return null
                            val seconds = reader.nextString()
                            if (!seconds.matches(Regex("[1-9][0-9]{0,2}"))) return null
                            "focus: $seconds"
                        }
                        "wifi_settings" -> {
                            if (reader.peek() != JsonToken.BOOLEAN || !reader.nextBoolean()) return null
                            "wifi"
                        }
                        else -> return null
                    }
                    reader.endObject()
                    if (planner.plan(command) == null || command.any(Character::isISOControl)) return null
                    commands += command
                }
                reader.endArray()
                reader.endObject()
                if (reader.peek() != JsonToken.END_DOCUMENT || commands.isEmpty() ||
                    commands.dropLast(1).contains("wifi")) return null
                commands.joinToString("\n").takeIf { it.length <= TaskEngine.MAX_INPUT_LENGTH }
            }
        } catch (_: java.io.IOException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }
}
