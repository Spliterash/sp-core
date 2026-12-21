package ru.spliterash.core.example.api

import org.springframework.stereotype.Component

@Component
class CoinsContentHandler : ContentHandler<CoinsContent> {
    override fun describe(content: CoinsContent) = "${content.amount} coins"
}
