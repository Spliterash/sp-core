package ru.spliterash.core.graphql

import org.aopalliance.intercept.MethodInterceptor
import org.springframework.aop.support.AopUtils
import org.springframework.aop.support.StaticMethodMatcherPointcutAdvisor
import org.springframework.core.Ordered
import ru.spliterash.core.annotations.ApiQuery
import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.security.policy.AccessPolicy
import java.lang.reflect.Method

/** Checks the permission an `@ApiQuery` function declares before the function, and its transaction, starts. */
class ApiQueryGuard(private val policy: () -> AccessPolicy, private val registry: () -> ApiRegistry) : StaticMethodMatcherPointcutAdvisor() {
    init {
        order = Ordered.HIGHEST_PRECEDENCE
        advice = MethodInterceptor { call ->
            permissions(AopUtils.getMostSpecificMethod(call.method, call.`this`?.javaClass)).forEach { policy().requireGrant(it) }
            call.proceed()
        }
    }

    override fun matches(method: Method, targetClass: Class<*>): Boolean = declared(AopUtils.getMostSpecificMethod(method, targetClass)).isNotEmpty()

    private fun declared(method: Method) = method.getAnnotationsByType(ApiQuery::class.java)

    private fun permissions(method: Method): List<EntityPermission<Any>> = declared(method).map {
        Perms.of(registry().entityByClass.getValue(it.entity.java).name, "queries." + it.name.ifEmpty { method.name })
    }
}
