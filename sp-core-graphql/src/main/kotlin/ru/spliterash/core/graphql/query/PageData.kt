package ru.spliterash.core.graphql.query

/** One page of a connection: [items] in the order of the sorting, with the cursor of each. */
class PageData<E>(val items: List<E>, val cursors: List<String?>, val hasNext: Boolean, val hasPrevious: Boolean)
