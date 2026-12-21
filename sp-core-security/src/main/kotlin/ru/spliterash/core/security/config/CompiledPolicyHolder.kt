package ru.spliterash.core.security.config

import ru.spliterash.core.security.policy.CompiledPolicy

/** The compiled policy of the manifest, or none for an application without the plugin. */
class CompiledPolicyHolder(val policy: CompiledPolicy?)
