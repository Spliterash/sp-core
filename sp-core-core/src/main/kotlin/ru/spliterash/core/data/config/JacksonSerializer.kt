package ru.spliterash.core.data.config

import com.github.kagkarlsson.scheduler.serializer.Serializer
import tools.jackson.databind.json.JsonMapper

internal class JacksonSerializer(private val mapper: JsonMapper) : Serializer {
    override fun serialize(data: Any?): ByteArray? = data?.let { mapper.writeValueAsBytes(it) }

    override fun <T : Any> deserialize(clazz: Class<T>, serializedData: ByteArray?): T? = serializedData?.let { mapper.readValue(it, clazz) }
}
