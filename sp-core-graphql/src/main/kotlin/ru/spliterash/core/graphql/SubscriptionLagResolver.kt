package ru.spliterash.core.graphql

import graphql.GraphQLError
import org.springframework.graphql.execution.SubscriptionExceptionResolverAdapter
import ru.spliterash.core.data.events.SubscriberLaggedException

/** Tells the client that its subscription ended because events were lost, so it subscribes again and re-reads. */
class SubscriptionLagResolver : SubscriptionExceptionResolverAdapter() {
    override fun resolveToSingleError(exception: Throwable): GraphQLError? =
        if (exception is SubscriberLaggedException) ApiGraphQlError(exception.message!!, ApiErrorType.SUBSCRIPTION_LAGGED, null, emptyList()) else null
}
