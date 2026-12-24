package ru.spliterash.core.security.policy

/**
 * What a query itself says about every row it can return, whoever asks.
 *
 * @property values the values a path can have (an enum by its name), from the filter of the query.
 * @property parentField the reference of the row to [parent], when the rows are the children of one record.
 */
class RowFacts(val values: Map<List<String>, Set<Any?>>, val parentField: String? = null, val parent: Any? = null)
