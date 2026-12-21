package ru.spliterash.core.keycloak

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Converter
import retrofit2.Retrofit
import tools.jackson.databind.json.JsonMapper
import java.lang.reflect.Type

internal class KeycloakJsonConverterFactory(private val mapper: JsonMapper) : Converter.Factory() {
    override fun responseBodyConverter(type: Type, annotations: Array<out Annotation>, retrofit: Retrofit): Converter<ResponseBody, *>? {
        if (type == Unit::class.java) return null
        val reader = mapper.readerFor(mapper.constructType(type))
        return Converter<ResponseBody, Any?> { body -> body.use { reader.readValue(it.byteStream()) } }
    }

    override fun requestBodyConverter(
        type: Type,
        parameterAnnotations: Array<out Annotation>,
        methodAnnotations: Array<out Annotation>,
        retrofit: Retrofit,
    ): Converter<*, RequestBody> {
        val writer = mapper.writerFor(mapper.constructType(type))
        return Converter<Any, RequestBody> { value -> writer.writeValueAsBytes(value).toRequestBody(JSON) }
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
