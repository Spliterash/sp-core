package ru.spliterash.core.graphql

import java.util.UUID

/** ‵me‵: who the caller is and what the roles give. */
class MeValue(val id: UUID?, val roles: List<String>, val permissions: List<GrantedPermission>)
