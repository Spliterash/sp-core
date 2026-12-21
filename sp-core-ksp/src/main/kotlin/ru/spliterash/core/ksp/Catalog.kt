package ru.spliterash.core.ksp

/** The permission catalog of a module, derived from the model only (design, section 2). */
object Catalog {
    private fun up(s: String) = s.replaceFirstChar { it.uppercase() }

    fun of(m: ModuleModel): List<PermissionEntry> {
        val out = ArrayList<PermissionEntry>()
        for (e in m.entities.filter { it.meta == null }) {
            fun add(op: String, conditional: Boolean, vararg path: String) = out.add(PermissionEntry("${e.name}.$op", e.name, op, conditional, path.toList()))
            add("read", true, "Read")
            add("list", false, "List")
            if (e.subscribe) add("subscribe", true, "Subscribe")
            if ("CREATE" in e.mutations) add("create", true, "Create")
            if ("UPDATE" in e.mutations) add("update", true, "Update")
            if ("DELETE" in e.mutations) add("delete", true, "Delete")
            if (e.audited) add("history", true, "History")
            for (c in m.connections.filter { it.parent == e.name && it.restricted }) add("relations.${c.name}", false, "Relations", up(c.name))
            for (q in m.queries.filter { it.entity == e.name }) add("queries.${q.name}", false, "Queries", up(q.name))
            for (s in m.subscriptions.filter { it.entity == e.name }) add("subscriptions.${s.name}", false, "Subscriptions", up(s.name))
            for (a in m.actions.filter { it.entity == e.name }) add("actions.${a.name}", true, "Actions", up(a.name))
            // Previewing and applying an instance is one right, with the conditions of the instance.
            if (e.template?.kind == "INSTANCE") add("actions.apply", true, "Actions", "Apply")
            // A closed meta is read through the holder, so its grant belongs to the holder.
            for (meta in m.entities.mapNotNull { it.meta }.filter { it.holder == e.name && it.restricted }) add("fields.${meta.field}.read", true, "Fields", up(meta.field), "Read")
            for (f in e.fields) {
                if (f.restrictedRead) add("fields.${f.name}.read", true, "Fields", up(f.name), "Read")
                if (f.restrictedWrite) add("fields.${f.name}.write", true, "Fields", up(f.name), "Write")
            }
            for (name in e.extras.flatMap { it.fields }.filter { it.restrictedWrite }.map { it.name }.distinct().sorted()) {
                add("fields.$name.write", true, "Fields", up(name), "Write")
            }
        }
        for (a in m.actions.filter { it.entity == null }) out.add(PermissionEntry("global.${a.name}", null, a.name, false, listOf(up(a.name))))
        return out.sortedBy { it.key }
    }
}
