package ru.spliterash.core.example.api

import org.springframework.stereotype.Component

@Component
class PackContentHandler : ContentHandler<PackContent> {
    override fun describe(content: PackContent) = "pack ${content.packId}"
}
