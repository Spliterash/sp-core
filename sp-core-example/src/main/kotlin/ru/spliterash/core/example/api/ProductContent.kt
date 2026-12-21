package ru.spliterash.core.example.api

import ru.spliterash.core.annotations.ExhaustiveHandler

/** What a reward pack gives. A new subtype without a [ContentHandler] fails the build. */
@ExhaustiveHandler(ContentHandler::class)
sealed interface ProductContent
