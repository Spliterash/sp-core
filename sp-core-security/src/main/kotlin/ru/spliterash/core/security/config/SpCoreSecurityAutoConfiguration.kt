package ru.spliterash.core.security.config

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.context.annotation.Bean
import org.springframework.core.io.ClassPathResource
import org.springframework.security.config.Customizer
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import ru.spliterash.core.annotations.PermissionCatalogSource
import ru.spliterash.core.security.policy.AccessPolicy
import ru.spliterash.core.security.policy.AllowAll
import ru.spliterash.core.security.policy.CompiledPolicy
import ru.spliterash.core.security.policy.EntityAccessor
import ru.spliterash.core.security.policy.PermissionCatalog
import ru.spliterash.core.security.policy.RolePolicyAccess
import ru.spliterash.core.security.principal.PrincipalResolver
import ru.spliterash.core.security.principal.SecurityContexts
import ru.spliterash.core.security.principal.TokenPrincipalResolver
import java.time.Clock

/**
 * The permission runtime: the catalog the code generated, the policy the build compiled, the principal of the thread.
 * HTTP authentication is not decided here; a module such as `sp-core-keycloak` adds its own filter chain.
 */
@AutoConfiguration(after = [ru.spliterash.core.data.config.SpCoreConcurrencyAutoConfiguration::class])
class SpCoreSecurityAutoConfiguration {
    private val log = LoggerFactory.getLogger(SpCoreSecurityAutoConfiguration::class.java)

    @Bean
    fun spCorePermissionCatalog(sources: ObjectProvider<PermissionCatalogSource>, builtin: ObjectProvider<BuiltinPermissions>): PermissionCatalog =
        PermissionCatalog(sources.orderedStream().toList().flatMap { it.permissions }, builtin.orderedStream().toList().flatMap { it.permissions })

    @Bean
    @ConditionalOnMissingBean
    fun spCoreCompiledPolicy(): CompiledPolicyHolder {
        val resource = ClassPathResource(MANIFEST)
        val policy = if (resource.exists()) resource.inputStream.use { CompiledPolicy.fromManifest(String(it.readBytes())) } else null
        return CompiledPolicyHolder(policy)
    }

    @Bean
    @ConditionalOnMissingBean(AccessPolicy::class)
    fun spCoreAccessPolicy(holder: CompiledPolicyHolder, catalog: PermissionCatalog, accessor: ObjectProvider<EntityAccessor>, clock: ObjectProvider<Clock>): AccessPolicy {
        val policy = holder.policy
        if (policy == null) {
            log.warn("The manifest has no permission policy: every permission is granted. Apply the sp-core application plugin to enable roles.")
            return AllowAll
        }
        return RolePolicyAccess(policy, { accessor.getObject() }, clock.getIfAvailable { Clock.systemUTC() }).also { it.verify(catalog) }
    }

    @Bean
    @ConditionalOnMissingBean
    fun spCorePrincipalResolver(): PrincipalResolver = TokenPrincipalResolver()

    @Bean
    fun spCoreSecurityContexts(resolver: PrincipalResolver) = SecurityContexts(resolver)

    /** Every request is permitted by the filter chain: the permission policy decides, with an anonymous caller when there is no token. */
    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnMissingBean(SecurityFilterChain::class)
    fun spCoreFilterChain(http: HttpSecurity): SecurityFilterChain = http
        .csrf { it.disable() }
        .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
        .authorizeHttpRequests { it.anyRequest().permitAll() }
        .build()

    companion object {
        const val MANIFEST = "META-INF/sp-core/manifest.json"
    }
}

/** The compiled policy of the manifest, or none for an application without the plugin. */
class CompiledPolicyHolder(val policy: CompiledPolicy?)

/** Permissions the runtime itself declares, such as the mutations of scheduled operations. */
class BuiltinPermissions(val permissions: List<ru.spliterash.core.annotations.Permission>)
