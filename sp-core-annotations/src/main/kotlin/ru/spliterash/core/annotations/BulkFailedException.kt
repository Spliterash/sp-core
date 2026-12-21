package ru.spliterash.core.annotations

/**
 * A bulk operation was not applied to any element; [items] explains the elements that failed.
 *
 * @property items the failed elements
 */
public class BulkFailedException(public val items: List<BulkItemFailure>) :
    CommonErrorException("Bulk operation failed for ${items.size} item(s)")
