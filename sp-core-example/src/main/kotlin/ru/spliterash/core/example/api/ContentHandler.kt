package ru.spliterash.core.example.api

interface ContentHandler<T : ProductContent> {
    fun describe(content: T): String
}
